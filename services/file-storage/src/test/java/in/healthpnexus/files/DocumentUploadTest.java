package in.healthpnexus.files;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@AutoConfigureMockMvc
class DocumentUploadTest {
    private static final byte[] PDF = "%PDF-1.4 test".getBytes();

    @Autowired
    MockMvc mvc;

    @MockitoBean
    FileStore files;

    @MockitoBean
    FhirDocuments documents;

    @Test
    void patientRoleCannotUpload() throws Exception {
        mvc.perform(upload("patient", PDF)).andExpect(status().isForbidden());
    }

    @Test
    void clinicianUploadsPdf() throws Exception {
        when(documents.patientExists("1")).thenReturn(true);
        when(documents.create(any(), any(), any(), any(), any(), any())).thenReturn("2");
        mvc.perform(upload("clinician", PDF)).andExpect(status().isCreated());
    }

    @Test
    void textFileNamedPdfIsRefused() throws Exception {
        mvc.perform(upload("clinician", "hello".getBytes())).andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(files);
    }

    @Test
    void unknownPatientStoresNothing() throws Exception {
        mvc.perform(upload("clinician", PDF)).andExpect(status().isNotFound());
        verifyNoInteractions(files);
    }

    @Test
    void removesFileWhenRecordCannotBeSaved() throws Exception {
        when(documents.patientExists("1")).thenReturn(true);
        when(documents.create(any(), any(), any(), any(), any(), any()))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY));
        mvc.perform(upload("clinician", PDF)).andExpect(status().isBadGateway());
        verify(files).delete(any());
    }

    @Test
    void versionedUploadNeedsAKey() throws Exception {
        when(documents.patientExists("1")).thenReturn(true);
        mvc.perform(versioned()).andExpect(status().is(422));
        verifyNoInteractions(files);
    }

    @Test
    void repeatedUploadStoresNothingNew() throws Exception {
        when(documents.patientExists("1")).thenReturn(true);
        when(documents.earlier(any())).thenReturn(java.util.Optional.of("2"));
        mvc.perform(versioned("key-12345678"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "true"));
        verifyNoInteractions(files);
    }

    private static RequestBuilder versioned(String... key) {
        var request = multipart("/api/v1/patients/1/documents");
        request.file(new MockMultipartFile("file", "report.pdf", "application/pdf", PDF));
        request.param("title", "Blood test");
        request.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_clinician")));
        if (key.length > 0) {
            request.header("Idempotency-Key", key[0]);
        }
        return request;
    }

    @Test
    void detectsPng() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0};
        assertTrue(FileType.detect(png).filter(FileType.PNG::equals).isPresent());
    }

    private static RequestBuilder upload(String role, byte[] content) {
        return multipart("/api/patients/1/documents")
                .file(new MockMultipartFile("file", "report.pdf", "application/pdf", content))
                .param("title", "Blood test")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
