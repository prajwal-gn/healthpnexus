package in.healthpnexus.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
class ConsentTest {
    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient db;

    final String patient = UUID.randomUUID().toString();
    final String doctor = UUID.randomUUID().toString();

    @MockitoBean
    PatientRecords records;

    final UUID clinic = UUID.randomUUID();
    final String record = UUID.randomUUID().toString();

    @BeforeEach
    void sharedClinic() {
        when(records.recordId(patient)).thenReturn(Optional.of(record));
        db.sql("INSERT INTO clinician (user_id, name, speciality) VALUES (?, 'Dr Test', '')")
                .param(doctor).update();
        db.sql("INSERT INTO clinic (id, name) VALUES (?, ?)").params(clinic, clinic.toString()).update();
        db.sql("INSERT INTO clinic_staff (clinic_id, user_id) VALUES (?, ?)").params(clinic, doctor).update();
        db.sql("INSERT INTO clinic_patient (clinic_id, patient_id) VALUES (?, ?)").params(clinic, record).update();
    }

    @Test
    void consentAloneIsNotEnough() throws Exception {
        grant("EVERYTHING");
        db.sql("DELETE FROM clinic_patient WHERE clinic_id = ?").param(clinic).update();
        expectAllowed("EVERYTHING", false);
    }

    @Test
    void noConsentMeansNoAccess() throws Exception {
        expectAllowed("LAB_REPORTS", false);
    }

    @Test
    void consentAllowsOnlyItsScope() throws Exception {
        grant("LAB_REPORTS");
        expectAllowed("LAB_REPORTS", true);
        expectAllowed("PRESCRIPTIONS", false);
        expectAllowed("EVERYTHING", false);
    }

    @Test
    void withdrawalTakesEffectImmediately() throws Exception {
        String id = grant("EVERYTHING");
        expectAllowed("PRESCRIPTIONS", true);
        mvc.perform(post("/api/consents/" + id + "/withdraw").with(user(patient, "patient")))
                .andExpect(status().isNoContent());
        expectAllowed("PRESCRIPTIONS", false);
    }

    @Test
    void withdrawalAlsoCoversRepeatedGrants() throws Exception {
        String first = grant("EVERYTHING");
        grant("EVERYTHING");
        mvc.perform(post("/api/consents/" + first + "/withdraw").with(user(patient, "patient")))
                .andExpect(status().isNoContent());
        expectAllowed("EVERYTHING", false);
    }

    @Test
    void anotherPatientCannotWithdraw() throws Exception {
        String id = grant("EVERYTHING");
        mvc.perform(post("/api/consents/" + id + "/withdraw").with(user("someone-else", "patient")))
                .andExpect(status().isNotFound());
        expectAllowed("EVERYTHING", true);
    }

    @Test
    void expiredConsentIsDenied() throws Exception {
        grant("EVERYTHING");
        db.sql("UPDATE consent SET expires_at = :past WHERE patient_id = :patient")
                .param("past", OffsetDateTime.now().minusDays(1))
                .param("patient", patient)
                .update();
        expectAllowed("EVERYTHING", false);
    }

    @Test
    void clinicianCannotGrantConsent() throws Exception {
        mvc.perform(post("/api/consents").with(user(doctor, "clinician"))
                        .contentType(MediaType.APPLICATION_JSON).content(grantBody("EVERYTHING")))
                .andExpect(status().isForbidden());
    }

    @Test
    void everyDecisionIsLogged() throws Exception {
        expectAllowed("LAB_REPORTS", false);
        grant("LAB_REPORTS");
        expectAllowed("LAB_REPORTS", true);
        int logged = db.sql("SELECT COUNT(*) FROM access_decision WHERE patient_id = :patient")
                .param("patient", patient)
                .query(Integer.class)
                .single();
        assertEquals(2, logged);
    }

    private String grantBody(String scope) {
        return """
                {"granteeId":"%s","purpose":"TREATMENT","scope":"%s","validDays":30}""".formatted(doctor, scope);
    }

    private String grant(String scope) throws Exception {
        String body = mvc.perform(post("/api/consents").with(user(patient, "patient"))
                        .contentType(MediaType.APPLICATION_JSON).content(grantBody(scope)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private void expectAllowed(String scope, boolean allowed) throws Exception {
        String body = """
                {"patientId":"%s","purpose":"TREATMENT","scope":"%s"}""".formatted(patient, scope);
        mvc.perform(post("/api/access/check").with(user(doctor, "clinician"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"allowed\":" + allowed + "}"));
    }

    private static RequestPostProcessor user(String id, String role) {
        return jwt().jwt(token -> token.subject(id))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
