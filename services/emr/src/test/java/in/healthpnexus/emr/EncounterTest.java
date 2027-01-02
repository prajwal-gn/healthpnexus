package in.healthpnexus.emr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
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
class EncounterTest {
    private static final String VALID = """
            {"type":"outpatient","reason":"Fever for 3 days"}""";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    FhirEncounters encounters;

    @MockitoBean
    FhirRecords records;

    @MockitoBean
    AccessClient access;

    @BeforeEach
    void linkedAdultWhoConsented() {
        when(records.patient("1")).thenReturn(Optional.of(Map.of("birthDate", "1990-01-01",
                "identifier", List.of(Map.of("system", FhirRecords.USER_SYSTEM, "value", "patient-login")))));
        when(access.mayReadRecord(anyString(), anyString())).thenReturn(true);
    }

    @Test
    void adminCannotRecordEncounter() throws Exception {
        mvc.perform(as("admin", VALID)).andExpect(status().isForbidden());
    }

    @Test
    void clinicianCanRecordEncounter() throws Exception {
        when(encounters.create(eq("1"), any(), any())).thenReturn(Optional.of("2"));
        mvc.perform(as("clinician", VALID)).andExpect(status().isCreated());
    }

    @Test
    void unknownPatientIsNotFound() throws Exception {
        when(encounters.create(any(), any(), any())).thenReturn(Optional.empty());
        mvc.perform(as("clinician", VALID)).andExpect(status().isNotFound());
    }

    @Test
    void noVisitWithoutConsent() throws Exception {
        when(access.mayReadRecord(anyString(), anyString())).thenReturn(false);
        mvc.perform(as("clinician", VALID)).andExpect(status().isNotFound());
        verify(encounters, never()).create(any(), any(), any());
    }

    @Test
    void reasonIsRequired() throws Exception {
        mvc.perform(as("clinician", "{\"type\":\"outpatient\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void buildsFhirEncounter() {
        var resource = FhirEncounters.toFhir("1", "doctor", new NewEncounter(NewEncounter.Type.emergency,
                OffsetDateTime.parse("2026-01-02T10:00:00Z"), "Chest pain"));
        assertEquals("Encounter", resource.get("resourceType"));
        assertEquals("EMER", ((Map<?, ?>) resource.get("class")).get("code"));
        assertEquals("Patient/1", ((Map<?, ?>) resource.get("subject")).get("reference"));
    }

    private static MockHttpServletRequestBuilder as(String role, String body) {
        return post("/api/patients/1/encounters").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
