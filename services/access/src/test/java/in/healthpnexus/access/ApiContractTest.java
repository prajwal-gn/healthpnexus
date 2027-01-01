package in.healthpnexus.access;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
class ApiContractTest {
    @Autowired
    MockMvc mvc;

    @Test
    void versionedPathWorksAndKeepsTheRequestId() throws Exception {
        mvc.perform(get("/api/v1/me").header("X-Request-Id", "req_test1").with(role("patient")))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "req_test1"));
    }

    @Test
    void missingSignInHasTheSharedShape() throws Exception {
        mvc.perform(get("/api/v1/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("unauthenticated"))
                .andExpect(jsonPath("$.error.requestId").isNotEmpty());
    }

    @Test
    void roleRulesAlsoApplyToVersionedPaths() throws Exception {
        mvc.perform(get("/api/v1/clinics/mine").with(role("patient")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("forbidden"));
    }

    @Test
    void invalidInputIs422OnlyOnVersionedPaths() throws Exception {
        mvc.perform(post("/api/v1/admin/clinics").with(role("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.error.code").value("validation_failed"));
        mvc.perform(post("/api/admin/clinics").with(role("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    private static RequestPostProcessor role(String name) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + name));
    }
}
