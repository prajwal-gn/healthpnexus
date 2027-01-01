package in.healthpnexus.verification;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ApiContractTest {
    @Autowired
    MockMvc mvc;

    @Test
    void missingSignInHasTheSharedShape() throws Exception {
        mvc.perform(get("/api/v1/patients/1/anything").header("X-Request-Id", "req_test1"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Request-Id", "req_test1"))
                .andExpect(jsonPath("$.error.code").value("unauthenticated"))
                .andExpect(jsonPath("$.error.requestId").value("req_test1"));
    }
}
