package in.healthpnexus.emr;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class PatientController {
    private static final Logger log = LoggerFactory.getLogger(PatientController.class);

    private final FhirPatients patients;

    PatientController(FhirPatients patients) {
        this.patients = patients;
    }

    @PostMapping("/api/patients")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> register(Authentication auth, @RequestBody NewPatient request) {
        String id = patients.create(validate(request))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT));
        // Log ids only, never names or phone numbers.
        log.info("patient registered id={} by={}", id, auth.getName());
        return Map.of("id", id);
    }

    record SearchRequest(String mobile) {
    }

    /** POST, so that the phone number does not appear in URLs or access logs. */
    @PostMapping("/api/patients/search")
    List<Map<String, String>> search(Authentication auth, @RequestBody SearchRequest request) {
        List<Map<String, String>> found = patients.findByMobile(mobile(request.mobile()));
        log.info("patient search by={} results={}", auth.getName(), found.size());
        return found;
    }

    /** Returns the number as +91XXXXXXXXXX, or rejects the request. */
    private static String mobile(String value) {
        String mobile = value == null ? "" : value.replaceAll("[ -]", "");
        if (mobile.startsWith("+91")) {
            mobile = mobile.substring(3);
        }
        if (!mobile.matches("[6-9][0-9]{9}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return "+91" + mobile;
    }

    private static NewPatient validate(NewPatient p) {
        String name = p.name() == null ? "" : p.name().strip();
        String mobile = mobile(p.mobile());
        String abha = p.abhaNumber() == null || p.abhaNumber().isBlank()
                ? null : p.abhaNumber().replaceAll("[ -]", "");
        LocalDate today = LocalDate.now();
        if (name.isEmpty() || name.length() > 200 || p.gender() == null
                || p.birthDate() == null || p.birthDate().isAfter(today)
                || p.birthDate().isBefore(today.minusYears(130))
                || (abha != null && !abha.matches("[0-9]{14}"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return new NewPatient(name, p.gender(), p.birthDate(), mobile, abha);
    }
}
