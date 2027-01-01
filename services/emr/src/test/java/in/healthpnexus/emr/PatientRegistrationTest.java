package in.healthpnexus.emr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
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

@SpringBootTest
@AutoConfigureMockMvc
class PatientRegistrationTest {
    private static final String VALID = """
            {"name":"Test Patient","gender":"female","birthDate":"1990-05-10","mobile":"9876543210"}""";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    FhirPatients patients;

    @Test
    void rejectsRequestWithoutToken() throws Exception {
        mvc.perform(request(VALID)).andExpect(status().isUnauthorized());
    }

    @Test
    void patientRoleCannotRegister() throws Exception {
        mvc.perform(as("patient", VALID)).andExpect(status().isForbidden());
    }

    @Test
    void clinicianCanRegister() throws Exception {
        when(patients.create(any())).thenReturn(Optional.of("1"));
        mvc.perform(as("clinician", VALID)).andExpect(status().isCreated());
    }

    @Test
    void rejectsBadMobileNumber() throws Exception {
        mvc.perform(as("clinician", VALID.replace("9876543210", "123")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void duplicateIsConflict() throws Exception {
        when(patients.create(any())).thenReturn(Optional.empty());
        mvc.perform(as("clinician", VALID)).andExpect(status().isConflict());
    }

    @Test
    void clinicianCanSearchByMobile() throws Exception {
        when(patients.findByMobile("+919876543210")).thenReturn(List.of());
        mvc.perform(search("clinician", "98765 43210")).andExpect(status().isOk());
        verify(patients).findByMobile("+919876543210");
    }

    @Test
    void patientRoleCannotSearch() throws Exception {
        mvc.perform(search("patient", "9876543210")).andExpect(status().isForbidden());
    }

    @Test
    void searchNeedsAFullMobileNumber() throws Exception {
        mvc.perform(search("clinician", "98765")).andExpect(status().isBadRequest());
    }

    private static MockHttpServletRequestBuilder search(String role, String mobile) {
        return post("/api/patients/search").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mobile\":\"" + mobile + "\"}")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    @Test
    void buildsFhirPatient() {
        var resource = FhirPatients.toFhir(new NewPatient("Test", NewPatient.Gender.male,
                LocalDate.of(2000, 1, 2), "+919876543210", null));
        assertEquals("Patient", resource.get("resourceType"));
        assertEquals("2000-01-02", resource.get("birthDate"));
        assertFalse(resource.containsKey("identifier"));
    }

    private static MockHttpServletRequestBuilder request(String body) {
        return post("/api/patients").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder as(String role, String body) {
        return request(body).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
