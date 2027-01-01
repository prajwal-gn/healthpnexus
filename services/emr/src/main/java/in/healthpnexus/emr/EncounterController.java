package in.healthpnexus.emr;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class EncounterController {
    private static final Logger log = LoggerFactory.getLogger(EncounterController.class);

    private final FhirEncounters encounters;

    EncounterController(FhirEncounters encounters) {
        this.encounters = encounters;
    }

    @PostMapping("/api/patients/{patientId}/encounters")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> record(Authentication auth, @PathVariable String patientId,
                               @RequestBody NewEncounter request) {
        if (!patientId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String id = encounters.create(patientId, auth.getName(), validate(request))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        log.info("encounter recorded id={} patient={} by={}", id, patientId, auth.getName());
        return Map.of("id", id);
    }

    private static NewEncounter validate(NewEncounter e) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime start = e.start() == null ? now : e.start();
        String reason = e.reason() == null ? "" : e.reason().strip();
        // Five minutes of slack covers clocks that differ slightly.
        if (e.type() == null || reason.isEmpty() || reason.length() > 500 || start.isAfter(now.plusMinutes(5))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return new NewEncounter(e.type(), start.truncatedTo(ChronoUnit.SECONDS), reason);
    }
}
