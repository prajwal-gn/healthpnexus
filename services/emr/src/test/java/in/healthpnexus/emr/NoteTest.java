package in.healthpnexus.emr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class NoteTest {
    private static final String INTAKE = "{\"complaint\":\"Fever\",\"temperatureC\":38.4}";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    FhirNotes notes;

    @MockitoBean
    FhirRecords records;

    @MockitoBean
    AccessClient access;

    @BeforeEach
    void linkedAdultWithAVisit() {
        when(records.patient("1")).thenReturn(Optional.of(Map.of("birthDate", "1990-01-01",
                "identifier", List.of(Map.of("system", FhirRecords.USER_SYSTEM, "value", "patient-login")))));
        when(access.mayReadRecord(anyString(), anyString())).thenReturn(true);
        when(notes.isVisitOf("1", "2")).thenReturn(true);
    }

    @Test
    void savesIntake() throws Exception {
        when(notes.saveIntake(anyString(), anyString(), anyString(), any())).thenReturn(Optional.of("9"));
        send("clinician", "/api/patients/1/encounters/2/intake", INTAKE).andExpect(status().isCreated());
    }

    @Test
    void secondIntakeIsConflict() throws Exception {
        when(notes.saveIntake(anyString(), anyString(), anyString(), any())).thenReturn(Optional.empty());
        send("clinician", "/api/patients/1/encounters/2/intake", INTAKE).andExpect(status().isConflict());
    }

    @Test
    void nothingIsSavedWithoutAccess() throws Exception {
        when(access.mayReadRecord(anyString(), anyString())).thenReturn(false);
        send("clinician", "/api/patients/1/encounters/2/intake", INTAKE).andExpect(status().isNotFound());
        verify(notes, never()).saveIntake(anyString(), anyString(), anyString(), any());
    }

    @Test
    void nurseCanSaveIntakeButNotAssess() throws Exception {
        when(notes.saveIntake(anyString(), anyString(), anyString(), any())).thenReturn(Optional.of("9"));
        send("nurse", "/api/patients/1/encounters/2/intake", INTAKE).andExpect(status().isCreated());
        send("nurse", "/api/patients/1/encounters/2/assessments", "{\"notes\":\"x\"}")
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCannotWriteNotes() throws Exception {
        send("admin", "/api/patients/1/encounters/2/assessments", "{\"notes\":\"x\"}")
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsImpossibleTemperature() throws Exception {
        send("clinician", "/api/patients/1/encounters/2/intake", INTAKE.replace("38.4", "384"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsWaistValueTogetherWithMissingReason() throws Exception {
        send("nurse", "/api/patients/1/encounters/2/intake",
                "{\"complaint\":\"Fever\",\"waistCm\":90,\"waistCmMissing\":\"UNKNOWN\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsFutureWaistDate() throws Exception {
        send("nurse", "/api/patients/1/encounters/2/intake",
                "{\"complaint\":\"Fever\",\"waistCm\":90,\"waistMeasuredOn\":\"2999-01-01\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyAClinicianFinishesAVisit() throws Exception {
        send("nurse", "/api/patients/1/encounters/2/finish", "{}").andExpect(status().isForbidden());
        verify(notes, never()).finishVisit(anyString());
        send("clinician", "/api/patients/1/encounters/2/finish", "{}").andExpect(status().isOk());
        verify(notes).finishVisit("2");
    }

    @Test
    void finishedVisitTakesNoIntake() throws Exception {
        when(notes.isFinished("2")).thenReturn(true);
        send("nurse", "/api/patients/1/encounters/2/intake", INTAKE).andExpect(status().isConflict());
        verify(notes, never()).saveIntake(anyString(), anyString(), anyString(), any());
    }

    @Test
    void intakeAddendumNeedsAnIntake() throws Exception {
        String path = "/api/patients/1/encounters/2/intake/addenda";
        when(notes.intakeId("2")).thenReturn(Optional.empty());
        send("nurse", path, "{\"text\":\"Correction\"}").andExpect(status().isNotFound());
        when(notes.intakeId("2")).thenReturn(Optional.of("7"));
        when(notes.saveIntakeAddendum("1", "2", "7", "user", "Correction")).thenReturn("8");
        send("nurse", path, "{\"text\":\"Correction\"}").andExpect(status().isCreated());
    }

    @Test
    void completenessWaitsForTheVisitToFinish() throws Exception {
        var request = get("/api/patients/1/encounters/2/completeness")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_nurse")));
        mvc.perform(request).andExpect(status().isConflict());
        when(notes.isFinished("2")).thenReturn(true);
        mvc.perform(request).andExpect(status().isOk());
    }

    @Test
    void anotherPatientsVisitIsNotFound() throws Exception {
        send("clinician", "/api/patients/1/encounters/3/assessments", "{\"notes\":\"x\"}")
                .andExpect(status().isNotFound());
    }

    @Test
    void intakeSurvivesTheRoundTrip() {
        var intake = new Intake("Fever", new BigDecimal("38.4"), 92, null, null, null, null, "",
                null, null, null, null, Intake.Missing.UNKNOWN, null, null);
        var read = FhirNotes.toIntake(FhirNotes.intakeResource("1", "2", "doctor", intake));
        assertEquals("Fever", read.get("complaint"));
        assertEquals(92, read.get("pulse"));
        assertEquals("doctor", read.get("recordedBy"));
        assertEquals("UNKNOWN", read.get("waistCmMissing"));
    }

    @Test
    void addendaSitUnderTheirAssessment() {
        List<Map<?, ?>> saved = List.of(
                Map.of("id", "1", "summary", "First"),
                Map.of("id", "2", "summary", "Later", "previous", Map.of("reference", "ClinicalImpression/1")));
        var assessments = FhirNotes.toAssessments(saved);
        assertEquals(1, assessments.size());
        assertEquals(1, ((List<?>) assessments.get(0).get("addenda")).size());
    }

    private ResultActions send(String role, String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
