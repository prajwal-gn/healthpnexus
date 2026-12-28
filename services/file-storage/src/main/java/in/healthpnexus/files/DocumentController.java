package in.healthpnexus.files;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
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
    private static final String BASE = "/api/patients/{patientId}/documents";

    private final FileStore files;
    private final FhirDocuments documents;
    private final ConsentGate consent;

    DocumentController(FileStore files, FhirDocuments documents, ConsentGate consent) {
        this.files = files;
        this.documents = documents;
        this.consent = consent;
    }

    @PostMapping(path = BASE, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> upload(Authentication auth, @PathVariable String patientId,
                               @RequestParam("file") MultipartFile file,
                               @RequestParam("title") String title) throws IOException {
        checkId(patientId);
        checkTitle(title);
        byte[] content = file.getBytes();
        FileType type = typeOf(content);
        if (!documents.patientExists(patientId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        String id = store(patientId, type, content, key ->
                documents.create(patientId, auth.getName(), title.strip(), key, type.mime, content));
        log.info("document uploaded id={} patient={} by={}", id, patientId, auth.getName());
        return Map.of("id", id);
    }

    @PostMapping(path = BASE + "/{documentId}/versions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> newVersion(Authentication auth, @PathVariable String patientId,
                                   @PathVariable String documentId,
                                   @RequestParam("file") MultipartFile file,
                                   @RequestParam("title") String title) throws IOException {
        checkId(patientId);
        checkTitle(title);
        byte[] content = file.getBytes();
        FileType type = typeOf(content);
        Map<String, Object> old = documentOf(patientId, documentId);
        if (!"current".equals(old.get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        String id = store(patientId, type, content, key ->
                documents.replace(old, patientId, auth.getName(), title.strip(), key, type.mime, content));
        log.info("document replaced old={} new={} by={}", documentId, id, auth.getName());
        return Map.of("id", id);
    }

    @GetMapping(BASE)
    List<Map<String, Object>> list(JwtAuthenticationToken auth, @PathVariable String patientId) {
        checkId(patientId);
        consent.require(auth, patientId);
        return documents.list(patientId).stream().map(doc -> {
            Map<String, Object> file = attachment(doc);
            return Map.of("id", doc.get("id"), "title", file.get("title"),
                    "contentType", file.get("contentType"), "status", doc.get("status"),
                    "date", doc.get("date"));
        }).toList();
    }

    @GetMapping(BASE + "/{documentId}/content")
    ResponseEntity<byte[]> download(JwtAuthenticationToken auth, @PathVariable String patientId,
                                    @PathVariable String documentId) {
        checkId(patientId);
        consent.require(auth, patientId);
        Map<String, Object> file = attachment(documentOf(patientId, documentId));
        String url = String.valueOf(file.get("url"));
        // Never follow a record that points at another patient's folder.
        if (!url.startsWith("urn:healthpnexus:file:patients/" + patientId + "/")) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
        byte[] content = files.get(url.substring("urn:healthpnexus:file:".length()));
        if (!FhirDocuments.sha1(content).equals(file.get("hash"))) {
            log.error("document damaged id={}", documentId);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
        FileType type = typeOf(content);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(type.mime))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("document-" + documentId + "." + type.name().toLowerCase())
                        .build().toString())
                .body(content);
    }

    private String store(String patientId, FileType type, byte[] content, Function<String, String> save) {
        String key = "patients/" + patientId + "/" + UUID.randomUUID();
        files.put(key, content, type.mime);
        try {
            return save.apply(key);
        } catch (RuntimeException e) {
            files.delete(key); // do not keep a file that no record points to
            throw e;
        }
    }

    private Map<String, Object> documentOf(String patientId, String documentId) {
        checkId(documentId);
        return documents.document(documentId)
                .filter(doc -> doc.get("subject") instanceof Map<?, ?> subject
                        && ("Patient/" + patientId).equals(subject.get("reference")))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static Map<String, Object> attachment(Map<String, Object> document) {
        Object first = ((List<?>) document.get("content")).get(0);
        return FhirDocuments.asMap(((Map<?, ?>) first).get("attachment"));
    }

    private static FileType typeOf(byte[] content) {
        return FileType.detect(content)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE));
    }

    private static void checkId(String id) {
        if (!id.matches("[A-Za-z0-9-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private static void checkTitle(String title) {
        if (title.isBlank() || title.length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }
}
