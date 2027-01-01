package in.healthpnexus.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class RetryKeyTest {
    @Autowired
    MockMvc mvc;

    final String patient = UUID.randomUUID().toString();

    @Test
    void versionedPathNeedsAKey() throws Exception {
        mvc.perform(grant(30)).andExpect(status().is(422));
    }

    @Test
    void repeatingARequestGivesTheSameConsent() throws Exception {
        String key = UUID.randomUUID().toString();
        String first = mvc.perform(grant(30).header("Idempotency-Key", key))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String again = mvc.perform(grant(30).header("Idempotency-Key", key))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();
        assertEquals((String) JsonPath.read(first, "$.data.id"), JsonPath.read(again, "$.data.id"));
        mvc.perform(grant(7).header("Idempotency-Key", key)).andExpect(status().is(422));
    }

    private MockHttpServletRequestBuilder grant(int days) {
        return post("/api/v1/consents")
                .with(jwt().jwt(token -> token.subject(patient))
                        .authorities(new SimpleGrantedAuthority("ROLE_patient")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"granteeId\":\"doctor-1\",\"purpose\":\"TREATMENT\",\"scope\":\"EVERYTHING\","
                        + "\"validDays\":" + days + "}");
    }
}
