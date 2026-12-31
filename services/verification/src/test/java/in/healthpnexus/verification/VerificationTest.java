package in.healthpnexus.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@AutoConfigureMockMvc
class VerificationTest {
    private static final String APPROVE = approval("10.2");

    @Autowired
    MockMvc mvc;

    @MockitoBean
    DraftFactsClient drafts;

    @MockitoBean
    DocumentsClient documents;

    @MockitoBean
    FhirResults fhir;

    final String patient = UUID.randomUUID().toString();
    final String base = "/api/patients/" + patient + "/verification-cases";

    @Test
    void approvalSavesOnceAndTellsDraftFacts() throws Exception {
        int id = givenCase(true);
        send(id, "approve", APPROVE).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        send(id, "approve", APPROVE).andExpect(status().isConflict());
        verify(fhir).save(any());
        verify(drafts).setStatus(eq(patient), eq(7L), eq("approved"), any());
    }

    @Test
    void approvalNeedsPatientConfirmation() throws Exception {
        int id = givenCase(true);
        send(id, "approve", "{\"collectedOn\":\"2026-05-01\"}").andExpect(status().isBadRequest());
        verifyNoInteractions(fhir);
    }

    @Test
    void supersededReportCannotBeApproved() throws Exception {
        int id = givenCase(false);
        send(id, "approve", APPROVE).andExpect(status().isConflict());
        verifyNoInteractions(fhir);
    }

    @Test
    void correctedValueIsSavedWithTheExtractedOne() throws Exception {
        int id = givenCase(true);
        send(id, "correct", "{\"correctedValue\":\"12.0\"}").andExpect(status().isOk());
        send(id, "approve", approval("12.0")).andExpect(status().isOk());
        var saved = ArgumentCaptor.forClass(VerifiedResult.class);
        verify(fhir).save(saved.capture());
        assertEquals(new BigDecimal("12.0"), saved.getValue().value());
        assertEquals("10.2 g/dL", saved.getValue().extractedAs());
    }

    @Test
    void valueCorrectedSinceReviewCannotBeApproved() throws Exception {
        int id = givenCase(true);
        send(id, "correct", "{\"correctedValue\":\"12.0\"}").andExpect(status().isOk());
        send(id, "approve", APPROVE).andExpect(status().isConflict());
        verifyNoInteractions(fhir);
        mvc.perform(get(base + "/" + id).with(role("clinician")))
                .andExpect(jsonPath("$.status").value("CORRECTION_PENDING"));
    }

    @Test
    void rejectionWritesNothing() throws Exception {
        int id = givenCase(true);
        send(id, "reject", "{\"reason\":\"wrong line\"}").andExpect(status().isOk());
        verifyNoInteractions(fhir);
    }

    @Test
    void failedSaveLeavesTheCasePending() throws Exception {
        int id = givenCase(true);
        doThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY)).when(fhir).save(any());
        send(id, "approve", APPROVE).andExpect(status().isBadGateway());
        mvc.perform(get(base + "/" + id).with(role("clinician")))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void patientsCannotReview() throws Exception {
        mvc.perform(get(base).with(role("patient"))).andExpect(status().isForbidden());
    }

    @Test
    void versionedEndpointsReturnSharedApiResponse() throws Exception {
        int id = givenCase(true);

        mvc.perform(get("/api/v1/patients/" + patient + "/verification-cases")
                        .with(role("clinician")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].id").value(id))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.timestamp").exists());

        mvc.perform(get("/api/v1/patients/" + patient + "/verification-cases/" + id)
                        .with(role("clinician")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(id));
    }

    @Test
    void consentRefusalStaysForbidden() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(403, -1);
            exchange.close();
        });
        server.start();
        try {
            var client = new DraftFactsClient("http://127.0.0.1:" + server.getAddress().getPort());
            var error = assertThrows(ResponseStatusException.class, () -> client.getDrafts("1", "Bearer x"));
            assertEquals(403, error.getStatusCode().value());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void buildsAnObservation() {
        var observation = FhirResults.observation(new VerifiedResult(1, "2", "3", "Haemoglobin",
                new BigDecimal("10.2"), "g/dL", null, null, LocalDate.of(2026, 5, 1), "doctor", null));
        assertEquals("final", observation.get("status"));
        assertEquals("2026-05-01", observation.get("effectiveDateTime"));
        assertEquals(Map.of("reference", "Patient/2"), observation.get("subject"));
    }

    private static String approval(String value) {
        return "{\"patientMatches\":true,\"collectedOn\":\"2026-05-01\",\"reviewedValue\":\""
                + value + "\",\"reviewedUnit\":\"g/dL\"}";
    }

    private int givenCase(boolean current) throws Exception {
        when(drafts.getDrafts(eq(patient), any())).thenReturn(List.of(new DraftFact(7L, "5", "Haemoglobin",
                "10.2", "g/dL", "13.0", "17.0", 1, "Haemoglobin: 10.2 g/dL", "draft")));
        when(documents.isCurrent(eq(patient), eq("5"), any())).thenReturn(current);
        String body = mvc.perform(get(base).with(role("clinician")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$[0].id");
    }

    private org.springframework.test.web.servlet.ResultActions send(int id, String action, String body)
            throws Exception {
        return mvc.perform(post(base + "/" + id + "/" + action).with(role("clinician"))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static RequestPostProcessor role(String name) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + name));
    }
}
