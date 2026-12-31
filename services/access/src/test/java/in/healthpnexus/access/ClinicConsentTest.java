package in.healthpnexus.access;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;
import java.util.UUID;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class ClinicConsentTest {
    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient db;

    @Autowired
    ConsentService consents;

    @MockitoBean
    PatientRecords records;

    final UUID clinic = UUID.randomUUID();
    final UUID member = UUID.randomUUID();
    final String patient = UUID.randomUUID().toString();
    final String record = UUID.randomUUID().toString();

    @BeforeEach
    void patientAndStaffMemberInOneClinic() throws Exception {
        when(records.recordId(patient)).thenReturn(Optional.of(record));
        db.sql("INSERT INTO clinician (user_id, name, speciality) VALUES (?, 'Test', '')")
                .param(member.toString()).update();
        db.sql("INSERT INTO clinic (id, name) VALUES (?, ?)").params(clinic, clinic.toString()).update();
        admin(put("/api/admin/clinics/" + clinic + "/staff/" + member));
        db.sql("INSERT INTO clinic_patient (clinic_id, patient_id) VALUES (?, ?)").params(clinic, record).update();
        consents.grant(patient, clinic.toString(), Purpose.TREATMENT, DataScope.EVERYTHING, 1);
    }

    @Test
    void clinicConsentNeedsAnAssignment() throws Exception {
        assertFalse(allowed());
        admin(put(assignment()));
        assertTrue(allowed());
        admin(delete(assignment()));
        assertFalse(allowed());
    }

    @Test
    void roleDecidesWhoIsCovered() throws Exception {
        admin(put(assignment()));
        role("front_desk");
        assertFalse(allowed());
        role("nurse");
        assertTrue(allowed());
    }

    @Test
    void patientCanListClinics() throws Exception {
        mvc.perform(get("/api/clinics").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_patient"))))
                .andExpect(status().isOk());
    }

    private boolean allowed() {
        return consents.check(member.toString(), patient, Purpose.TREATMENT, DataScope.EVERYTHING);
    }

    private String assignment() {
        return "/api/admin/clinics/" + clinic + "/patients/" + record + "/assignments/" + member;
    }

    private void role(String name) throws Exception {
        admin(put("/api/admin/clinics/" + clinic + "/staff/" + member)
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"" + name + "\"}"));
    }

    private void admin(MockHttpServletRequestBuilder request) throws Exception {
        mvc.perform(request.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_admin"))))
                .andExpect(status().isNoContent());
    }
}
