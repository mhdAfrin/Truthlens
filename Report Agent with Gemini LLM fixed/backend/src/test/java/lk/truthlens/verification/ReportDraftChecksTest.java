package lk.truthlens.verification;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import static lk.truthlens.verification.ReportGenerationAgentTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportDraftChecksTest {
    private final GeminiVerificationClient client = mock(GeminiVerificationClient.class);
    private final ReportGenerationAgent agent = new ReportGenerationAgent(new GeminiReportWriter(client));

    @Test void rejectsWrongNumbersAndUnknownSources() throws Exception {
        var wrong = draft().put("verificationSummary", "The record shows 901 households.");
        assertFalse(ReportDraftChecks.accepts(sample(), wrong));
        var invented = draft();
        invented.withArray("summaryEvidenceIds").add("C1-E888");
        assertFalse(ReportDraftChecks.accepts(sample(), invented));
    }

    @Test void laterUpdateCannotDecideTheMorningClaim() throws Exception {
        var wrong = draft();
        wrong.putArray("discrepancyEvidenceIds").add("C1-E2");
        when(client.complete(eq("generate_report"), anyMap(), anyString(), any())).thenReturn(wrong);
        var output = agent.generate(sample());
        assertEquals("TEMPLATE", output.at("/narrative/method").asText());
        assertTrue(output.at("/narrative/keyDiscrepancy").isNull());
    }

    @Test void providerFailureKeepsResults() throws Exception {
        when(client.complete(eq("generate_report"), anyMap(), anyString(), any())).thenThrow(new VerificationFailure("timeout"));
        var output = agent.generate(sample());
        assertEquals("TEMPLATE", output.at("/narrative/method").asText());
        assertEquals(75, output.at("/claims/0/evidenceScore").asInt());
        assertEquals("Contradicted", output.at("/summary/verdict").asText());
    }

    @Test void invalidTotalIsHiddenAndInputIsPreserved() throws Exception {
        var input = sample();
        ((ObjectNode)input.at("/claims/0")).put("evidenceScore", 90);
        when(client.complete(anyString(), anyMap(), anyString(), any())).thenReturn(draft());
        var result = agent.generate(input);
        assertTrue(result.at("/claims/0/evidenceScore").isMissingNode());
        assertTrue(result.at("/claims/0/scoreIssue").isTextual());
        assertEquals(90, input.at("/claims/0/evidenceScore").asInt());
    }

    @Test void insufficientEvidenceUsesSavedFindings() throws Exception {
        var input = sample();
        ((ObjectNode)input.at("/claims/0")).put("finding", "Insufficient evidence")
                .put("explanation", "No applicable record.").remove(java.util.List.of("evidenceScore","scoreBreakdown"));
        ((ObjectNode)input.path("summary")).put("conclusion", "Insufficient evidence.");
        var result = agent.generate(input);
        assertEquals("TEMPLATE", result.at("/narrative/method").asText());
        assertTrue(result.at("/claims/0/evidenceScore").isMissingNode());
        verifyNoInteractions(client);
    }
}
