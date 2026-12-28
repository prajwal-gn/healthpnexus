package in.healthpnexus.emr;

import java.time.LocalDate;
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

    private static NewPatient validate(NewPatient p) {
        String name = p.name() == null ? "" : p.name().strip();
        String mobile = p.mobile() == null ? "" : p.mobile().replaceAll("[ -]", "");
        if (mobile.startsWith("+91")) {
            mobile = mobile.substring(3);
        }
        String abha = p.abhaNumber() == null || p.abhaNumber().isBlank()
                ? null : p.abhaNumber().replaceAll("[ -]", "");
        LocalDate today = LocalDate.now();
        if (name.isEmpty() || name.length() > 200 || p.gender() == null
                || p.birthDate() == null || p.birthDate().isAfter(today)
                || p.birthDate().isBefore(today.minusYears(130))
                || !mobile.matches("[6-9][0-9]{9}")
                || (abha != null && !abha.matches("[0-9]{14}"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return new NewPatient(name, p.gender(), p.birthDate(), "+91" + mobile, abha);
    }
}
