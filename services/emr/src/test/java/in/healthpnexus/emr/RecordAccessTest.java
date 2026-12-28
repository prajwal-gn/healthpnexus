package in.healthpnexus.emr;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@AutoConfigureMockMvc
class RecordAccessTest {
    private static final String USER = "11111111-1111-1111-1111-111111111111";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    FhirRecords records;

    @MockitoBean
    AccessClient access;

    @Test
    void consentAllowsReading() throws Exception {
        givenPatient("1990-01-01", true);
        when(access.mayReadRecord(any(), any())).thenReturn(true);
        mvc.perform(get("/api/patients/1/record").with(role("clinician"))).andExpect(status().isOk());
    }

    @Test
    void noConsentIsDenied() throws Exception {
        givenPatient("1990-01-01", true);
        when(access.mayReadRecord(any(), any())).thenReturn(false);
        mvc.perform(get("/api/patients/1/record").with(role("clinician"))).andExpect(status().isForbidden());
    }

    @Test
    void unlinkedPatientIsDenied() throws Exception {
        givenPatient("1990-01-01", false);
        mvc.perform(get("/api/patients/1/record").with(role("clinician"))).andExpect(status().isForbidden());
        verifyNoInteractions(access);
    }

    @Test
    void childIsDenied() throws Exception {
        givenPatient(LocalDate.now().minusYears(10).toString(), true);
        mvc.perform(get("/api/patients/1/record").with(role("clinician"))).andExpect(status().isForbidden());
        verifyNoInteractions(access);
    }

    @Test
    void adminCannotReadRecords() throws Exception {
        mvc.perform(get("/api/patients/1/record").with(role("admin"))).andExpect(status().isForbidden());
    }

    @Test
    void onlyAdminCanLinkLogins() throws Exception {
        givenPatient("1990-01-01", false);
        String body = "{\"userId\":\"" + USER + "\"}";
        mvc.perform(post("/api/patients/1/login-link").with(role("clinician"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/patients/1/login-link").with(role("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
    }

    @Test
    void unreachableAccessServiceReturnsNothing() {
        AccessClient offline = new AccessClient("http://127.0.0.1:1");
        assertThrows(ResponseStatusException.class, () -> offline.mayReadRecord("token", USER));
    }

    private void givenPatient(String birthDate, boolean linked) {
        List<Object> identifiers = linked
                ? List.of(Map.of("system", FhirRecords.USER_SYSTEM, "value", USER))
                : List.of();
        Map<String, Object> patient = Map.of("resourceType", "Patient", "id", "1",
                "birthDate", birthDate, "identifier", identifiers);
        when(records.patient("1")).thenReturn(Optional.of(patient));
    }

    private static RequestPostProcessor role(String name) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + name));
    }
}
