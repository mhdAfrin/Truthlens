package lk.truthlens.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportInputTest {

    @Test
    void readsSampleClaimAndChecksScore() throws IOException {
        JsonNode report;
        try (InputStream input = getClass().getResourceAsStream("/report/sample-report.json")) {
            assertNotNull(input, "Place sample-report.json in src/test/resources/report/");
            report = new ObjectMapper().readTree(input);
        }

        // These expected values belong only to the fictional Phase 1 sample.
        assertEquals("DEMO_001", report.path("id").asText());
        assertEquals(1, report.path("claims").size());
        JsonNode claim = report.path("claims").path(0);
        assertEquals("Contradicted", claim.path("finding").asText());
        assertEquals("Moderate", claim.path("confidence").asText());
        assertEquals(75, claim.path("evidenceScore").asInt());
        assertEquals(2, claim.path("evidence").size());

        System.out.println("Article: " + report.path("title").asText());
        System.out.println("Claim: " + claim.path("text").asText());
        System.out.println("Verdict: " + claim.path("finding").asText());
        System.out.println("Confidence: " + claim.path("confidence").asText());
        for (JsonNode source : claim.path("evidence")) {
            System.out.println(source.path("id").asText() + ": " + source.path("quote").asText()
                    + " (" + source.path("relationship").asText() + ")");
        }

        // Check the supplied points without assigning a new verdict or score.
        JsonNode factors = claim.path("scoreBreakdown");
        assertEquals(5, factors.size());
        int total = 0;
        int maximum = 0;
        for (JsonNode factor : factors) {
            assertTrue(factor.path("points").isInt());
            assertTrue(factor.path("maximum").isInt());
            int points = factor.path("points").asInt();
            int limit = factor.path("maximum").asInt();
            assertTrue(points >= 0 && points <= limit, factor.path("factor").asText());
            total += points;
            maximum += limit;
        }
        assertEquals(100, maximum);
        assertEquals(claim.path("evidenceScore").asInt(), total, "Score breakdown mismatch");
        System.out.println("Evidence score: " + total + "/" + maximum);
    }
}
