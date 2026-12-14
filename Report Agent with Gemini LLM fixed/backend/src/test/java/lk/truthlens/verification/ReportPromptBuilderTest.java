package lk.truthlens.verification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class ReportPromptBuilderTest {
    private ObjectNode sample() throws IOException {
        try (var input = getClass().getResourceAsStream("/report/sample-report.json")) {
            assertNotNull(input, "Place sample-report.json in src/test/resources/report/");
            return new ObjectMapper().readValue(input, ObjectNode.class);
        }
    }

    @Test
    void preparesTheSampleForGemini() throws IOException {
        var data = ReportPromptBuilder.buildData(sample());
        var claim = data.at("/claims/0");
        assertEquals("Contradicted", claim.path("finding").asText());
        assertEquals("Moderate", claim.path("confidence").asText());
        assertEquals(75, claim.path("evidenceScore").asInt());
        assertEquals("C1-E1", claim.at("/contradictingEvidenceIds/0").asText());
        assertEquals("Contradicts claim", claim.at("/evidence/0/relationship").asText());
        assertEquals("Context only", claim.at("/evidence/1/relationship").asText());
        assertFalse(data.has("content"));
        assertFalse(claim.has("retrieval"));
        System.out.println("Gemini instructions (preview only)");
        System.out.println(ReportPromptBuilder.INSTRUCTIONS);
        System.out.println("Report data (preview only)");
        System.out.println(data.toPrettyString());
    }

    @Test
    void leavesMissingScoresUnassigned() throws IOException {
        var report = sample();
        ((ObjectNode) report.at("/claims/0")).remove("evidenceScore");
        var data = ReportPromptBuilder.buildData(report);
        assertFalse(data.at("/claims/0").has("evidenceScore"));
    }

    @Test
    void rejectsAnUnfinishedReport() throws IOException {
        var report = sample();
        report.put("stage", "SEARCHING_EVIDENCE");
        assertThrows(IllegalArgumentException.class, () -> ReportPromptBuilder.buildData(report));
    }
}
