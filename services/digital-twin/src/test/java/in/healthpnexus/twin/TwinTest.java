package in.healthpnexus.twin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class TwinTest {
    @Autowired
    MockMvc mvc;

    @MockitoBean
    FhirReader fhir;

    @MockitoBean
    AccessClient access;

    @Test
    void consentAllowsTheSummary() throws Exception {
        givenPatient("1990-01-01", true);
        when(access.mayReadRecord(any(), any())).thenReturn(true);
        when(fhir.newest(any(), any(), any())).thenReturn(new FhirReader.Found(List.of(), true));
        mvc.perform(twinAs("clinician"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.patientId").value("1"))
                .andExpect(jsonPath("$.complete").value(true));
    }

    @Test
    void noConsentReadsNothing() throws Exception {
        givenPatient("1990-01-01", true);
        when(access.mayReadRecord(any(), any())).thenReturn(false);
        mvc.perform(twinAs("clinician")).andExpect(status().isForbidden());
        verify(fhir, never()).newest(any(), any(), any());
    }

    @Test
    void unlinkedPatientIsDenied() throws Exception {
        givenPatient("1990-01-01", false);
        mvc.perform(twinAs("clinician")).andExpect(status().isForbidden());
        verifyNoInteractions(access);
    }

    @Test
    void childIsDenied() throws Exception {
        givenPatient(LocalDate.now().minusYears(10).toString(), true);
        mvc.perform(twinAs("clinician")).andExpect(status().isForbidden());
        verifyNoInteractions(access);
    }

    @Test
    void adminCannotReadTheSummary() throws Exception {
        mvc.perform(twinAs("admin")).andExpect(status().isForbidden());
    }

    @Test
    void olderAllergyStaysVisible() {
        var newer = intake("2026-03-01", "pulse", Map.of("valueInteger", 80));
        var older = intake("2026-01-01", "allergies", Map.of("valueString", "Penicillin"));
        var twin = build(List.of(newer, older), List.of(), List.of());
        assertEquals("Penicillin", twin.allergyNotes().get(0).text());
        assertEquals("2026-03-01", twin.vitals().recordedAt());
        assertEquals(Map.of("pulse", 80), twin.vitals().values());
    }

    @Test
    void latestResultComesFirstAndIsCompared() {
        var twin = build(List.of(), List.of(),
                List.of(result("2026-03-01", 11.0, "g/dL"), result("2026-01-01", 14.0, "g/dL")));
        var haemoglobin = twin.results().get(0);
        assertEquals("low", haemoglobin.latest().range());
        assertEquals("within", haemoglobin.earlier().get(0).range());
    }

    @Test
    void differentUnitsAreNotMixed() {
        var twin = build(List.of(), List.of(),
                List.of(result("2026-03-01", 11.0, "g/dL"), result("2026-01-01", 110.0, "g/L")));
        assertEquals(2, twin.results().size());
    }

    @Test
    void onlyActiveOrdersAreOpen() {
        var twin = build(List.of(), List.of(Map.of("id", "1", "status", "active"),
                Map.of("id", "2", "status", "completed"), Map.of("id", "3", "status", "revoked")), List.of());
        assertEquals(1, twin.openOrders().size());
    }

    @Test
    void emptyRecordIsNotFilledIn() {
        var twin = build(List.of(), List.of(), List.of());
        assertNull(twin.vitals());
        assertNull(twin.lastVisit());
    }

    private static TwinBuilder.Twin build(List<Map<?, ?>> intakes, List<Map<?, ?>> orders,
                                          List<Map<?, ?>> results) {
        return TwinBuilder.build("1", List.of(), intakes, orders, results, true);
    }

    private static Map<?, ?> intake(String date, String linkId, Map<String, Object> answer) {
        return Map.of("authored", date, "item", List.of(Map.of("linkId", linkId, "answer", List.of(answer))));
    }

    private static Map<?, ?> result(String date, double value, String unit) {
        return Map.of("status", "final", "code", Map.of("text", "Haemoglobin"), "effectiveDateTime", date,
                "valueQuantity", Map.of("value", value, "unit", unit),
                "referenceRange", List.of(Map.of("low", Map.of("value", 13), "high", Map.of("value", 17))));
    }

    private void givenPatient(String birthDate, boolean linked) {
        List<Object> identifiers = linked
                ? List.of(Map.of("system", "urn:healthpnexus:user-id", "value",
                        "11111111-1111-1111-1111-111111111111"))
                : List.of();
        when(fhir.patient("1")).thenReturn(Optional.of(Map.of("resourceType", "Patient", "id", "1",
                "birthDate", birthDate, "identifier", identifiers)));
    }

    private static MockHttpServletRequestBuilder twinAs(String role) {
        return get("/api/patients/1/twin")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
