package in.healthpnexus.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@AutoConfigureMockMvc
class OrdersTest {
    private static final String VALID = "{\"test\":\"Complete blood count\"}";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    FhirOrders orders;

    @MockitoBean
    AccessClient access;

    @Test
    void consentAllowsOrdering() throws Exception {
        givenPatient("1990-01-01", true);
        when(access.mayReadRecord(any(), any())).thenReturn(true);
        when(orders.create(any(), any(), any(), any())).thenReturn("9");
        mvc.perform(create(VALID)).andExpect(status().isCreated());
    }

    @Test
    void noConsentMeansNoOrder() throws Exception {
        givenPatient("1990-01-01", true);
        when(access.mayReadRecord(any(), any())).thenReturn(false);
        mvc.perform(create(VALID)).andExpect(status().isNotFound());
        verify(orders, never()).create(any(), any(), any(), any());
    }

    @Test
    void noConsentMeansNoList() throws Exception {
        givenPatient("1990-01-01", true);
        when(access.mayReadRecord(any(), any())).thenReturn(false);
        mvc.perform(get("/api/patients/1/orders").with(role("clinician"))).andExpect(status().isNotFound());
        verify(orders, never()).orders(any());
    }

    @Test
    void unlinkedPatientIsDenied() throws Exception {
        givenPatient("1990-01-01", false);
        mvc.perform(create(VALID)).andExpect(status().isNotFound());
        verifyNoInteractions(access);
    }

    @Test
    void childIsDenied() throws Exception {
        givenPatient(LocalDate.now().minusYears(10).toString(), true);
        mvc.perform(create(VALID)).andExpect(status().isNotFound());
        verifyNoInteractions(access);
    }

    @Test
    void adminCannotOrder() throws Exception {
        mvc.perform(post("/api/patients/1/orders").with(role("admin"))
                .contentType(MediaType.APPLICATION_JSON).content(VALID)).andExpect(status().isForbidden());
    }

    @Test
    void testNameIsRequired() throws Exception {
        mvc.perform(create("{\"test\":\" \"}")).andExpect(status().isBadRequest());
    }

    @Test
    void cancellingNeedsAReason() throws Exception {
        mvc.perform(post("/api/patients/1/orders/9/status").with(role("clinician"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"cancelled\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void buildsFhirServiceRequest() {
        var resource = FhirOrders.toFhir("1", "doctor", "Lipid profile", "");
        assertEquals("ServiceRequest", resource.get("resourceType"));
        assertEquals("active", resource.get("status"));
        assertEquals("Patient/1", ((Map<?, ?>) resource.get("subject")).get("reference"));
    }

    @Test
    void activeOrderCanBeCancelled() {
        var changed = FhirOrders.changed(order("active"), "1", "revoked", "duplicate");
        assertEquals("revoked", changed.get("status"));
        assertEquals(List.of(Map.of("text", "Cancelled: duplicate")), changed.get("note"));
    }

    @Test
    void finishedOrderCannotChange() {
        var error = assertThrows(ResponseStatusException.class,
                () -> FhirOrders.changed(order("completed"), "1", "revoked", "duplicate"));
        assertEquals(409, error.getStatusCode().value());
    }

    @Test
    void anotherPatientsOrderIsNotFound() {
        var error = assertThrows(ResponseStatusException.class,
                () -> FhirOrders.changed(order("active"), "2", "completed", ""));
        assertEquals(404, error.getStatusCode().value());
    }

    @Test
    void ordererCanSignOnce() {
        var signed = FhirOrders.signed(orderedBy("doctor"), "1", "doctor");
        assertEquals(1, ((List<?>) signed.get("extension")).size());
        var error = assertThrows(ResponseStatusException.class,
                () -> FhirOrders.signed(signed, "1", "doctor"));
        assertEquals(409, error.getStatusCode().value());
    }

    @Test
    void anotherClinicianCanSignADraft() {
        var signed = FhirOrders.signed(orderedBy("nurse"), "1", "doctor");
        assertEquals(1, ((List<?>) signed.get("extension")).size());
    }

    @Test
    void nurseCannotSign() throws Exception {
        mvc.perform(post("/api/patients/1/orders/2/sign").with(role("nurse"))).andExpect(status().isForbidden());
    }

    private static Map<String, Object> orderedBy(String clinician) {
        return FhirOrders.toFhir("1", clinician, "Lipid profile", "");
    }

    private static Map<String, Object> order(String state) {
        return Map.of("resourceType", "ServiceRequest", "id", "9", "status", state,
                "subject", Map.of("reference", "Patient/1"));
    }

    private void givenPatient(String birthDate, boolean linked) {
        List<Object> identifiers = linked
                ? List.of(Map.of("system", FhirOrders.USER_SYSTEM, "value", "11111111-1111-1111-1111-111111111111"))
                : List.of();
        when(orders.patient("1")).thenReturn(Optional.of(Map.of("resourceType", "Patient", "id", "1",
                "birthDate", birthDate, "identifier", identifiers)));
    }

    private static MockHttpServletRequestBuilder create(String body) {
        return post("/api/patients/1/orders").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(role("clinician"));
    }

    private static RequestPostProcessor role(String name) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + name));
    }
}
