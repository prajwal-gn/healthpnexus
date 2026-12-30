package in.healthpnexus.access;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class ClinicTest {
    @Autowired
    MockMvc mvc;

    final String doctor = UUID.randomUUID().toString();

    @Test
    void clinicianSeesOwnClinicAndPatients() throws Exception {
        String clinic = givenClinicWithDoctor();
        assign(clinic, doctor).andExpect(status().isNoContent());
        mine(doctor).andExpect(jsonPath("$[0].patients[0].patientId").value("101"))
                .andExpect(jsonPath("$[0].patients[0].clinicianId").value(doctor));
        mine(UUID.randomUUID().toString()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void removedClinicianSeesNothing() throws Exception {
        String clinic = givenClinicWithDoctor();
        assign(clinic, doctor).andExpect(status().isNoContent());
        send("admin", delete("/api/admin/clinics/" + clinic + "/staff/" + doctor), null)
                .andExpect(status().isNoContent());
        mine(doctor).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void onlyStaffCanBeAssigned() throws Exception {
        assign(givenClinicWithDoctor(), UUID.randomUUID().toString()).andExpect(status().isConflict());
    }

    @Test
    void clinicianCannotCreateClinic() throws Exception {
        send("clinician", post("/api/admin/clinics"), "{\"name\":\"X\"}").andExpect(status().isForbidden());
    }

    private String givenClinicWithDoctor() throws Exception {
        send("admin", put("/api/admin/clinicians/" + doctor), "{\"name\":\"Dr Test\"}")
                .andExpect(status().isNoContent());
        String body = send("admin", post("/api/admin/clinics"), "{\"name\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String clinic = JsonPath.read(body, "$.id");
        send("admin", put("/api/admin/clinics/" + clinic + "/staff/" + doctor), null)
                .andExpect(status().isNoContent());
        return clinic;
    }

    private ResultActions assign(String clinic, String clinician) throws Exception {
        return send("admin", put("/api/admin/clinics/" + clinic + "/patients/101"),
                "{\"clinicianId\":\"" + clinician + "\"}");
    }

    private ResultActions mine(String user) throws Exception {
        return mvc.perform(get("/api/clinics/mine").with(jwt().jwt(t -> t.subject(user))
                        .authorities(new SimpleGrantedAuthority("ROLE_clinician"))))
                .andExpect(status().isOk());
    }

    private ResultActions send(String role, MockHttpServletRequestBuilder request, String body) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
