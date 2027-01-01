package in.healthpnexus.emr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

class IdempotencyTest {
    private final RestClient.Builder builder = RestClient.builder().baseUrl("http://fhir");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    @BeforeEach
    void repeatedRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/test");
        request.addHeader("Idempotency-Key", "key-12345678");
        request.setUserPrincipal(() -> "doctor");
        request.setAttribute(Idempotency.BODY_HASH, "abc");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void repeatReturnsTheFirstResource() {
        fhirAlreadyHas("abc");
        assertEquals("7", Idempotency.create(builder.build(), "Thing", Map.of()));
        server.verify();
    }

    @Test
    void sameKeyWithOtherContentIsRefused() {
        fhirAlreadyHas("different");
        var error = assertThrows(ResponseStatusException.class,
                () -> Idempotency.create(builder.build(), "Thing", Map.of()));
        assertEquals(422, error.getStatusCode().value());
    }

    @Test
    void versionedPathRefusesARequestWithoutAKey() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/test");
        request.setAttribute(RequestFilter.V1, true);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        var error = assertThrows(ResponseStatusException.class,
                () -> Idempotency.create(builder.build(), "Thing", Map.of()));
        assertEquals(422, error.getStatusCode().value());
        server.verify(); // nothing was sent to FHIR
    }

    @Test
    void patientKeepsTheAbhaNumberNextToTheKey() {
        Map<String, Object> patient = new java.util.LinkedHashMap<>();
        patient.put("identifier", java.util.List.of(Map.of("system", "abha", "value", "1")));
        var identifiers = (java.util.List<?>) FhirPatients.withRetry(patient, Idempotency.retry()).get("identifier");
        assertEquals(3, identifiers.size());
    }

    /** FHIR answers 200 to the conditional create, then returns the match. */
    private void fhirAlreadyHas(String hash) {
        server.expect(method(HttpMethod.POST)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(method(HttpMethod.GET)).andRespond(withSuccess("""
                {"entry":[{"resource":{"id":"7","identifier":[
                  {"system":"urn:healthpnexus:request-hash","value":"%s"}]}}]}""".formatted(hash),
                MediaType.APPLICATION_JSON));
    }
}
