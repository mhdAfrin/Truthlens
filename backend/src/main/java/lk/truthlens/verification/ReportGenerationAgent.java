package lk.truthlens.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

@Service
final class ReportGenerationAgent {
    private final GeminiReportWriter writer;

    ReportGenerationAgent(GeminiReportWriter writer) {
        this.writer = writer;
    }

    // Never mutate the snapshot used by the verification workflow.
    ObjectNode generate(ObjectNode snapshot) {
        ObjectNode report = snapshot.deepCopy();
        if (report.hasNonNull("narrative") || !"REPORT_READY".equals(report.path("stage").asText())
                || !"COMPLETED".equals(report.path("status").asText())
                || !report.path("claims").isArray() || report.path("claims").isEmpty()) {
            return report;
        }
        JsonNode draft = writer.draft(report);
        ObjectNode narrative = report.putObject("narrative");
        narrative.put("method", "GEMINI");
        for (String field : new String[]{"verificationSummary", "summaryEvidenceIds",
                "keyDiscrepancy", "discrepancyEvidenceIds", "limitations"}) {
            narrative.set(field, draft.path(field).deepCopy());
        }
        return report;
    }
}
