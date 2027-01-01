package in.healthpnexus.access;

import java.io.IOException;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Every error has the shape {"error": {"code", "message", "requestId"}}. */
@RestControllerAdvice
public class ApiErrors extends ResponseEntityExceptionHandler {
    private final AuditLog audit;

    ApiErrors(AuditLog audit) {
        this.audit = audit;
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest request) {
        HttpServletRequest http = ((ServletWebRequest) request).getRequest();
        // The contract uses 422 for invalid input. The unversioned paths keep 400.
        if (status.value() == 400 && http.getAttribute(RequestFilter.V1) != null) {
            status = HttpStatus.valueOf(422);
        }
        if (status.value() == 403 && http.getUserPrincipal() != null) {
            audit.add(http.getUserPrincipal().getName(), "request.denied",
                    http.getMethod() + " " + http.getRequestURI(), null, null, false);
        }
        // Only reasons written in our own code are shown; framework messages may repeat input.
        String reason = ex instanceof ResponseStatusException e ? e.getReason() : null;
        Object error = Map.of("error", Map.of(
                "code", code(status.value()),
                "message", reason != null ? reason : message(status.value()),
                "requestId", String.valueOf(http.getAttribute(RequestFilter.REQUEST_ID))));
        return new ResponseEntity<>(error, headers, status);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception ex, WebRequest request) {
        logger.error("Unexpected error", ex);
        return handleExceptionInternal(ex, null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    /** For errors raised by security, before any controller runs. The text is all fixed or checked. */
    static void write(HttpServletRequest request, HttpServletResponse response, int status) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"error\":{\"code\":\"" + code(status) + "\",\"message\":\"" + message(status)
                + "\",\"requestId\":\"" + request.getAttribute(RequestFilter.REQUEST_ID) + "\"}}");
    }

    private static String code(int status) {
        return switch (status) {
            case 401 -> "unauthenticated";
            case 403 -> "forbidden";
            case 404 -> "not_found";
            case 409 -> "conflict";
            case 422 -> "validation_failed";
            case 503 -> "unavailable";
            default -> status < 500 ? "bad_request" : "internal_error";
        };
    }

    private static String message(int status) {
        return switch (status) {
            case 401 -> "Sign in again.";
            case 403 -> "You are not allowed to do this.";
            case 404 -> "Not found.";
            case 409 -> "This is not allowed in the current state.";
            case 422 -> "Check the information you entered.";
            case 503 -> "Temporarily unavailable. Try again.";
            default -> status < 500 ? "The request is not valid." : "Something went wrong.";
        };
    }
}
