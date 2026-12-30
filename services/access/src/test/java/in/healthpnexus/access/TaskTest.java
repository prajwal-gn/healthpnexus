package in.healthpnexus.access;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
class TaskTest {
    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient db;

    @Autowired
    ConsentService consents;

    @MockitoBean
    PatientRecords records;

    final String doctor = UUID.randomUUID().toString();
    final String colleague = UUID.randomUUID().toString();
    final String patient = UUID.randomUUID().toString();
    final String record = UUID.randomUUID().toString();

    @BeforeEach
    void twoCliniciansAndAPatientInOneClinic() {
        when(records.find(record)).thenReturn(Optional.of(new PatientRecords.Patient(patient, "1990-01-01")));
        when(records.recordId(patient)).thenReturn(Optional.of(record));
        UUID clinic = UUID.randomUUID();
        db.sql("INSERT INTO clinic (id, name) VALUES (?, ?)").params(clinic, clinic.toString()).update();
        for (String user : new String[] {doctor, colleague}) {
            db.sql("INSERT INTO clinician (user_id, name, speciality) VALUES (?, 'Dr Test', '')")
                    .param(user).update();
            db.sql("INSERT INTO clinic_staff (clinic_id, user_id) VALUES (?, ?)").params(clinic, user).update();
        }
        db.sql("INSERT INTO clinic_patient (clinic_id, patient_id) VALUES (?, ?)").params(clinic, record).update();
    }

    @Test
    void assigneeFinishesTheTaskOnce() throws Exception {
        consent();
        String id = JsonPath.read(create(colleague).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(get("/api/tasks").with(clinician(colleague)))
                .andExpect(jsonPath("$[0].status").value("OPEN"));
        done(id, doctor).andExpect(status().isForbidden());
        done(id, UUID.randomUUID().toString()).andExpect(status().isNotFound());
        done(id, colleague).andExpect(status().isNoContent());
        done(id, colleague).andExpect(status().isConflict());
    }

    @Test
    void noConsentMeansNoTask() throws Exception {
        create(colleague).andExpect(status().isForbidden());
    }

    @Test
    void assigneeMustBeInTheClinic() throws Exception {
        consent();
        create(UUID.randomUUID().toString()).andExpect(status().isConflict());
    }

    private void consent() {
        consents.grant(patient, doctor, Purpose.TREATMENT, DataScope.EVERYTHING, 1);
    }

    private ResultActions create(String assignee) throws Exception {
        return mvc.perform(post("/api/tasks").with(clinician(doctor)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Review report\",\"patientId\":\"" + record + "\",\"assigneeId\":\""
                        + assignee + "\",\"dueOn\":\"2027-01-02\"}"));
    }

    private ResultActions done(String id, String user) throws Exception {
        return mvc.perform(post("/api/tasks/" + id + "/done").with(clinician(user)));
    }

    private static RequestPostProcessor clinician(String user) {
        return jwt().jwt(t -> t.subject(user)).authorities(new SimpleGrantedAuthority("ROLE_clinician"));
    }
}
