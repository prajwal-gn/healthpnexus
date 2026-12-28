package in.healthpnexus.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class AccessSecurityTest {
    @Autowired
    MockMvc mvc;

    @Test
    void rejectsRequestWithoutToken() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void clinicianCannotUseAdminEndpoint() throws Exception {
        mvc.perform(get("/api/admin/ping")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_clinician"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanUseAdminEndpoint() throws Exception {
        mvc.perform(get("/api/admin/ping")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_admin"))))
                .andExpect(status().isOk());
    }

    @Test
    void readsRolesFromKeycloakToken() {
        Jwt token = Jwt.withTokenValue("test")
                .header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("patient")))
                .build();
        var authorities = new KeycloakRoleConverter().convert(token);
        assertEquals("ROLE_patient", authorities.iterator().next().getAuthority());
    }
}
