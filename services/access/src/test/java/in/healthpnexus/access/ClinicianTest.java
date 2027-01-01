package in.healthpnexus.access;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
class ClinicianTest {
    @Autowired
    MockMvc mvc;

    final String doctor = UUID.randomUUID().toString();

    @Test
    void patientSeesWhatTheAdminSaved() throws Exception {
        save("admin", "Dr Old").andExpect(status().isNoContent());
        save("admin", "Dr New").andExpect(status().isNoContent());
        mvc.perform(get("/api/clinicians").with(role("patient")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.userId == '" + doctor + "')].name").value("Dr New"));
    }

    @Test
    void onlyAdminCanSave() throws Exception {
        save("clinician", "Dr Test").andExpect(status().isForbidden());
    }

    @Test
    void nameIsRequired() throws Exception {
        save("admin", " ").andExpect(status().isBadRequest());
    }

    @Test
    void clinicianCannotReadTheList() throws Exception {
        mvc.perform(get("/api/clinicians").with(role("clinician"))).andExpect(status().isForbidden());
    }

    private ResultActions save(String as, String name) throws Exception {
        return mvc.perform(put("/api/admin/clinicians/" + doctor).with(role(as))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"speciality\":\"General medicine\"}"));
    }

    private static RequestPostProcessor role(String name) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + name));
    }
}
