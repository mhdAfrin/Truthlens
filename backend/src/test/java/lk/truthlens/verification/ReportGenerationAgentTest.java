package lk.truthlens.verification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportGenerationAgentTest {
    private final GeminiVerificationClient client = mock(GeminiVerificationClient.class);
    private final ReportGenerationAgent agent = new ReportGenerationAgent(new GeminiReportWriter(client));

    static ObjectNode sample() throws IOException {
        try (var stream = ReportGenerationAgentTest.class.getResourceAsStream("/report/sample-report.json")) {
            assertNotNull(stream, "Missing sample-report.json");
            return new ObjectMapper().readValue(stream, ObjectNode.class);
        }
    }

    static ObjectNode draft() throws IOException {
        return new ObjectMapper().readValue("""
            {
              "verificationSummary": "At 10 a.m., the article reported 200 households while the bulletin recorded 120. The 4 p.m. update reported 200.",
              "summaryEvidenceIds": ["C1-E1","C1-E2"],
              "keyDiscrepancy": "At 10 a.m. the article reported 200 households and the bulletin recorded 120.",
              "discrepancyEvidenceIds": ["C1-E1"],
              "limitations": ["Only one independent morning record was available."]
            }
            """, ObjectNode.class);
    }

    @Test
    void attachesOnlyNarrativeAndReusesIt() throws IOException {
        var input = sample();
        when(client.complete(eq("generate_report"), anyMap(), anyString(), any())).thenReturn(draft().put("evidenceScore", 99));
        var output = agent.generate(input);
        assertFalse(input.has("narrative"));
        assertEquals("GEMINI", output.at("/narrative/method").asText());
        assertFalse(output.at("/narrative").has("evidenceScore"));
        assertEquals(input.get("claims"), output.get("claims"));
        assertEquals(input.get("summary"), output.get("summary"));
        assertEquals(output, agent.generate(output));
        verify(client, times(1)).complete(eq("generate_report"), anyMap(), anyString(), any());
    }

    @Test
    void skipsIncompleteAndEmptyReports() throws IOException {
        var input = sample().put("stage", "FAILED");
        assertFalse(agent.generate(input).has("narrative"));
        input.put("stage", "REPORT_READY").putArray("claims");
        assertFalse(agent.generate(input).has("narrative"));
        verifyNoInteractions(client);
    }
}
