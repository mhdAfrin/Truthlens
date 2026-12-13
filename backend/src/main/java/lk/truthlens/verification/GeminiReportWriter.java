package lk.truthlens.verification;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Produces a draft. The report agent must validate its facts before publication. */
@Component
final class GeminiReportWriter {
    private static final Map<String, Object> TEXT = Map.of("type", "string");
    private static final Map<String, Object> STRINGS = GeminiVerificationClient.array(TEXT);
    private static final Map<String, Object> SCHEMA = GeminiVerificationClient.object(Map.of(
        "verificationSummary", TEXT,
        "summaryEvidenceIds", STRINGS,
        "keyDiscrepancy", Map.of("type", List.of("string", "null")),
        "discrepancyEvidenceIds", STRINGS,
        "limitations", STRINGS
    ));

    private final GeminiVerificationClient client;

    GeminiReportWriter(GeminiVerificationClient client) {
        this.client = client;
    }

    JsonNode draft(JsonNode report) {
        var data = ReportPromptBuilder.buildData(report);
        var result = client.complete("generate_report", SCHEMA, ReportPromptBuilder.INSTRUCTIONS, data);
        var summary = result.path("verificationSummary");
        if (!summary.isTextual() || summary.asText().isBlank()) {
            throw new VerificationFailure("Gemini returned no report summary.");
        }
        var discrepancy = result.path("keyDiscrepancy");
        if (!discrepancy.isNull() && !discrepancy.isTextual()) {
            throw new VerificationFailure("The report needs a discrepancy string or null.");
        }
        for (String field : List.of("summaryEvidenceIds", "discrepancyEvidenceIds", "limitations")) {
            var values = result.path(field);
            if (!values.isArray()) {
                throw new VerificationFailure("Expected an array for " + field);
            }
            for (JsonNode value : values) {
                if (!value.isTextual() || value.asText().isBlank()) {
                    throw new VerificationFailure("Invalid entry in " + field);
                }
            }
        }
        return result;
    }
}
