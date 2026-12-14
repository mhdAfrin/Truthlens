package lk.truthlens.verification;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClaimVerdictServiceTest {
    private static final String EXCERPT = "The bank began operations in 1950.";
    private static final String SOURCE = "https://www.cbsl.gov.lk/record";
    private final ObjectMapper json = new ObjectMapper();
    private final GeminiVerificationClient gemini = mock(GeminiVerificationClient.class);
    private final ClaimVerdictService verdicts = new ClaimVerdictService(gemini);

    @Test
    void approvedSupportingCitationKeepsTheFetchedQuoteAndUrl() throws Exception {
        var claim = claim();
        reply("Supported", List.of(citation("C1-E1", "Supports claim")));
        verdicts.assess(List.of(claim));
        assertEquals("Supported", claim.get("finding"));
        assertEquals(List.of(EXCERPT), claim.get("support"));
        assertTrue(claim.get("evidence").toString().contains(SOURCE));
        assertTrue(claim.get("evidence").toString().contains("The passage gives the year of the same event."));
    }

    @Test
    void changedYearKeepsTheConflictingExcerpt() throws Exception {
        var claim = claim();
        claim.put("text", "The bank began operations in 1951.");
        reply("Contradicted", List.of(citation("C1-E1", "Contradicts claim")));
        verdicts.assess(List.of(claim));
        assertEquals("Contradicted", claim.get("finding"));
        assertEquals(List.of(EXCERPT), claim.get("against"));
    }

    @Test
    void unknownOrMissingCitationsCannotProduceAVerdict() throws Exception {
        List<List<Map<String, String>>> badCitations = List.of(List.of(),
            List.of(citation("C2-E1", "Supports claim")),
            List.of(citation("C1-E1", "Unrecognized relationship")));
        for (var citations : badCitations) {
            var claim = claim();
            reply("Supported", citations);
            verdicts.assess(List.of(claim));
            assertEquals(true, claim.get("assessmentFailed"));
            assertEquals("Not assessed", claim.get("finding"));
        }
    }

    @Test
    void aPassageAboutADifferentEventIsDemotedToContextNotCounted() throws Exception {
        // 1948 independence / 1949 law / 1950 opening: the passage is about another event.
        reply("Supported", List.of(detailed("C1-E1", "Supports claim", "MISMATCH", "MATCH", "NOT_IN_CLAIM")));
        var claim = claim();
        verdicts.assess(List.of(claim));
        assertEquals("Insufficient evidence", claim.get("finding"));
        var item = (Map<?, ?>) ((List<?>) claim.get("evidence")).get(0);
        assertEquals("Context only", item.get("relationship"));
        assertNull(claim.get("assessmentFailed"));
    }

    @Test
    void supportNeedsTheDateTheClaimDependsOn() {
        reply("Supported", List.of(detailed("C1-E1", "Supports claim", "MATCH", "NOT_STATED", "NOT_IN_CLAIM", "MATCH")));
        var claim = claim();
        verdicts.assess(List.of(claim));
        assertEquals("Insufficient evidence", claim.get("finding"));
    }

    @Test
    void sameEventWithAMismatchedDateContradicts() {
        reply("Contradicted", List.of(detailed("C1-E1", "Contradicts claim", "MATCH", "MISMATCH", "NOT_IN_CLAIM", "MATCH")));
        var claim = claim();
        verdicts.assess(List.of(claim));
        assertEquals("Contradicted", claim.get("finding"));
    }

    @Test
    void sameEventWithoutAConflictingDetailCannotContradict() {
        reply("Contradicted", List.of(detailed("C1-E1", "Contradicts claim", "MATCH", "MATCH", "NOT_IN_CLAIM", "MATCH")));
        var claim = claim();
        verdicts.assess(List.of(claim));
        assertEquals("Insufficient evidence", claim.get("finding"));
    }

    @Test
    void supportFromOnlyTheSubmittedPageIsLabelledAsSourceOnly() {
        reply("Supported", List.of(detailed("C1-E1", "Supports claim", "MATCH", "MATCH", "MATCH", "NOT_IN_CLAIM")));
        var claim = claim();
        claim.put("evidence", List.of(Map.of("id", "C1-E1", "quote", EXCERPT, "url", SOURCE,
            "relationship", "Context only", "sourceType", "Submitted official article")));
        verdicts.assess(List.of(claim));
        assertEquals("Supported", claim.get("finding"));
        assertEquals("SOURCE_ONLY", claim.get("supportBasis"));
        assertTrue(claim.get("evidence").toString().contains("independenceNote"));
    }

    @Test
    void providerFailureKeepsFetchedEvidenceAndMarksTheClaimIncomplete() {
        var claim = claim();
        when(gemini.complete(anyString(), anyMap(), anyString(), any()))
            .thenThrow(new VerificationFailure("Gemini unavailable."));
        verdicts.assess(List.of(claim));
        assertEquals(true, claim.get("assessmentFailed"));
            assertEquals("Not assessed", claim.get("finding"));
        assertTrue(claim.get("evidence").toString().contains(EXCERPT));
    }

    @Test
    void explicitReversalCanContradictWithoutChangingTheDateOrAmount() {
        var claim = claim();
        claim.put("text", "The board approved the proposal.");
        claim.put("evidence", List.of(Map.of("id", "C1-E1", "quote", "The board rejected the proposal.", "url", SOURCE)));
        var citation = new HashMap<>(detailed("C1-E1", "Contradicts claim", "MATCH", "NOT_IN_CLAIM", "NOT_IN_CLAIM"));
        citation.put("assertion", "MISMATCH");
        reply("Contradicted", List.of(citation));
        verdicts.assess(List.of(claim));
        assertEquals("Contradicted", claim.get("finding"));
    }

    @Test
    void offListEvidenceNeverReachesTheModel() {
        var claim = claim();
        claim.put("evidence", List.of(Map.of("id", "C1-E1", "quote", EXCERPT,
            "url", "https://en.wikipedia.org/wiki/Example")));
        verdicts.assess(List.of(claim));
        assertEquals(true, claim.get("assessmentFailed"));
        verifyNoInteractions(gemini);
    }

    private void reply(String finding, List<Map<String, String>> citations) {
        when(gemini.complete(eq("assess_claims"), anyMap(), anyString(), any())).thenReturn(json.valueToTree(Map.of(
            "findings", List.of(Map.of("claimId", 1, "finding", finding,
                "reason", "The official record gives the year.", "citations", citations))
        )));
    }

    private static Map<String, String> detailed(String id, String relation, String event, String date, String number) {
        return detailed(id, relation, event, date, number, "MATCH");
    }

    private static Map<String, String> detailed(String id, String relation, String event, String date, String number,
                                                String subject) {
        return Map.of("evidenceId", id, "relationship", relation, "subject", subject, "event", event, "assertion", "MATCH",
            "date", date, "number", number, "reason", "The passage was compared with the claim.");
    }

    private static Map<String, String> citation(String id, String relation) {
        return Map.of("evidenceId", id, "relationship", relation,
            "subject", "MATCH", "event", "MATCH", "assertion", "MATCH", "date", relation.equals("Contradicts claim") ? "MISMATCH" : "MATCH",
            "number", "NOT_IN_CLAIM", "reason", "The passage gives the year of the same event.");
    }

    private static Map<String, Object> claim() {
        var claim = new LinkedHashMap<String, Object>();
        claim.put("id", 1);
        claim.put("searchStatus", "RESULTS_FOUND");
        // Worded differently from the passage, so the word-for-word shortcut does not apply.
        claim.put("text", "The bank started operating during 1950.");
        claim.put("originalPassage", EXCERPT);
        claim.put("claimType", "Factual claim");
        claim.put("evidence", List.of(Map.of(
            "id", "C1-E1", "quote", EXCERPT, "url", SOURCE, "relationship", "Context only"
        )));
        return claim;
    }
}
