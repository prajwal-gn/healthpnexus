package in.healthpnexus.verification;

import in.healthpnexus.common.ApiResponse;

import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

@RestControllerAdvice
public class ApiResponseAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(
            MethodParameter returnType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(
            Object body,
            MethodParameter returnType,
            MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request,
            ServerHttpResponse response) {

        // RequestFilter removes "v1" from the path, so ask it instead of reading the path.
        if (!(request instanceof org.springframework.http.server.ServletServerHttpRequest servletRequest)
                || servletRequest.getServletRequest().getAttribute(RequestFilter.V1) == null) {
            return body;
        }

        if (body == null || body instanceof ApiResponse<?>) {
            return body;
        }

        if (response.getHeaders().getContentType() != null
                && response.getHeaders().getContentType().includes(MediaType.APPLICATION_PROBLEM_JSON)) {
            return body;
        }

        if (response instanceof org.springframework.http.server.ServletServerHttpResponse servletResponse
                && servletResponse.getServletResponse().getStatus() >= 400) {
            return body;
        }

        return ApiResponse.success("Request completed successfully", body);
    }
}
