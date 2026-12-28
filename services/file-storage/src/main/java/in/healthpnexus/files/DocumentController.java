package in.healthpnexus.files;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class DocumentController {
    private static final Logger log = LoggerFactory.getLogger(DocumentController.class);

    private final FileStore files;
    private final FhirDocuments documents;

    DocumentController(FileStore files, FhirDocuments documents) {
        this.files = files;
        this.documents = documents;
    }

    @PostMapping(path = "/api/patients/{patientId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> upload(Authentication auth, @PathVariable String patientId,
                               @RequestParam("file") MultipartFile file,
                               @RequestParam("title") String title) throws IOException {
        if (!patientId.matches("[A-Za-z0-9-]{1,64}") || title.isBlank() || title.length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        byte[] content = file.getBytes();
        FileType type = FileType.detect(content)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE));
        if (!documents.patientExists(patientId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        String key = "patients/" + patientId + "/" + UUID.randomUUID();
        files.put(key, content, type.mime);
        String id;
        try {
            id = documents.create(patientId, auth.getName(), title.strip(), key, type.mime, content);
        } catch (RuntimeException e) {
            files.delete(key); // do not keep a file that no record points to
            throw e;
        }
        log.info("document uploaded id={} patient={} by={}", id, patientId, auth.getName());
        return Map.of("id", id);
    }
}
