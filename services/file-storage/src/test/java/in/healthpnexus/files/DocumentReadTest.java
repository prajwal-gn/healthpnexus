package in.healthpnexus.files;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
class DocumentReadTest {
    private static final byte[] PDF = "%PDF-1.4 test".getBytes();
    private static final String DOWNLOAD = "/api/patients/1/documents/5/content";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    FileStore files;

    @MockitoBean
    FhirDocuments documents;

    @MockitoBean
    AccessClient access;

    @Test
    void downloadsWithConsent() throws Exception {
        givenPatient(true);
        givenDocument("1", "current");
        when(files.get("patients/1/abc")).thenReturn(PDF);
        mvc.perform(get(DOWNLOAD).with(role("clinician")))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF));
    }

    @Test
    void noConsentMeansNoDownload() throws Exception {
        givenPatient(false);
        mvc.perform(get(DOWNLOAD).with(role("clinician"))).andExpect(status().isForbidden());
        verifyNoInteractions(files);
    }

    @Test
    void anotherPatientsDocumentIsNotFound() throws Exception {
        givenPatient(true);
        givenDocument("2", "current");
        mvc.perform(get(DOWNLOAD).with(role("clinician"))).andExpect(status().isNotFound());
        verifyNoInteractions(files);
    }

    @Test
    void damagedFileIsNotReturned() throws Exception {
        givenPatient(true);
        givenDocument("1", "current");
        when(files.get(any())).thenReturn("%PDF-1.4 changed".getBytes());
        mvc.perform(get(DOWNLOAD).with(role("clinician"))).andExpect(status().isInternalServerError());
    }

    @Test
    void supersededDocumentCannotBeReplaced() throws Exception {
        givenDocument("1", "superseded");
        mvc.perform(multipart("/api/patients/1/documents/5/versions")
                        .file(new MockMultipartFile("file", "a.pdf", "application/pdf", PDF))
                        .param("title", "Corrected")
                        .with(role("clinician")))
                .andExpect(status().isConflict());
        verifyNoInteractions(files);
    }

    @Test
    void adminCannotList() throws Exception {
        mvc.perform(get("/api/patients/1/documents").with(role("admin"))).andExpect(status().isForbidden());
    }

    private void givenPatient(boolean consent) {
        Map<String, Object> patient = Map.of("birthDate", "1990-01-01", "identifier",
                List.of(Map.of("system", "urn:healthpnexus:user-id", "value", "u1")));
        when(documents.patient("1")).thenReturn(Optional.of(patient));
        when(access.mayReadRecord(any(), any())).thenReturn(consent);
    }

    private void givenDocument(String patientId, String state) {
        Map<String, Object> file = Map.of("url", "urn:healthpnexus:file:patients/1/abc",
                "hash", FhirDocuments.sha1(PDF));
        Map<String, Object> document = Map.of("id", "5", "status", state,
                "subject", Map.of("reference", "Patient/" + patientId),
                "content", List.of(Map.of("attachment", file)));
        when(documents.document("5")).thenReturn(Optional.of(document));
    }

    private static RequestPostProcessor role(String name) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + name));
    }
}
