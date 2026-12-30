package in.healthpnexus.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class GraphTest {
    @Autowired
    MockMvc mvc;

    @MockitoBean
    FhirReader fhir;

    @MockitoBean
    AccessClient access;

    @Test
    void consentAllowsTheGraph() throws Exception {
        givenPatient("1990-01-01", true);
        when(access.mayReadRecord(any(), any())).thenReturn(true);
        when(fhir.search(any(), any())).thenReturn(new FhirReader.Found(List.of(), true));
        mvc.perform(graphAs("clinician"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nodes[0].type").value("patient"))
                .andExpect(jsonPath("$.complete").value(true));
    }

    @Test
    void noConsentReadsNothing() throws Exception {
        givenPatient("1990-01-01", true);
        when(access.mayReadRecord(any(), any())).thenReturn(false);
        mvc.perform(graphAs("clinician")).andExpect(status().isForbidden());
        verify(fhir, never()).search(any(), any());
    }

    @Test
    void unlinkedPatientIsDenied() throws Exception {
        givenPatient("1990-01-01", false);
        mvc.perform(graphAs("clinician")).andExpect(status().isForbidden());
        verifyNoInteractions(access);
    }

    @Test
    void childIsDenied() throws Exception {
        givenPatient(LocalDate.now().minusYears(10).toString(), true);
        mvc.perform(graphAs("clinician")).andExpect(status().isForbidden());
        verifyNoInteractions(access);
    }

    @Test
    void adminCannotReadTheGraph() throws Exception {
        mvc.perform(graphAs("admin")).andExpect(status().isForbidden());
    }

    @Test
    void linksFollowTheRecord() {
        var graph = GraphBuilder.build(Map.of("id", "1"),
                List.of(Map.of("id", "2")),
                List.of(Map.of("id", "3", "encounter", Map.of("reference", "Encounter/2"))),
                List.of(Map.of("id", "5", "previous", Map.of("reference", "ClinicalImpression/4")),
                        Map.of("id", "4", "encounter", Map.of("reference", "Encounter/2"))),
                List.of(Map.of("id", "6", "code", Map.of("text", "Lipid profile"))),
                List.of(Map.of("id", "7", "derivedFrom",
                        List.of(Map.of("reference", "DocumentReference/abc")))),
                true);
        assertEquals(8, graph.nodes().size());
        assertEquals(7, graph.edges().size());
        assertTrue(graph.edges().contains(
                new GraphBuilder.Edge("Encounter/2", "ClinicalImpression/4", "has_assessment")));
        assertTrue(graph.edges().contains(
                new GraphBuilder.Edge("ClinicalImpression/4", "ClinicalImpression/5", "has_addendum")));
        assertTrue(graph.edges().contains(
                new GraphBuilder.Edge("Observation/7", "DocumentReference/abc", "extracted_from")));
    }

    @Test
    void twoResultsShareOneDocumentNode() {
        var source = List.of(Map.of("reference", "DocumentReference/abc"));
        var graph = GraphBuilder.build(Map.of("id", "1"), List.of(), List.of(), List.of(), List.of(),
                List.of(Map.of("id", "7", "derivedFrom", source), Map.of("id", "8", "derivedFrom", source)),
                true);
        assertEquals(4, graph.nodes().size());
        assertEquals(4, graph.edges().size());
    }

    private void givenPatient(String birthDate, boolean linked) {
        List<Object> identifiers = linked
                ? List.of(Map.of("system", "urn:healthpnexus:user-id", "value",
                        "11111111-1111-1111-1111-111111111111"))
                : List.of();
        when(fhir.patient("1")).thenReturn(Optional.of(Map.of("resourceType", "Patient", "id", "1",
                "birthDate", birthDate, "identifier", identifiers)));
    }

    private static MockHttpServletRequestBuilder graphAs(String role) {
        return get("/api/patients/1/graph")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
