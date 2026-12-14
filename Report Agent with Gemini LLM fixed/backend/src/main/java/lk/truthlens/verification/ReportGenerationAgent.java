package lk.truthlens.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
final class ReportGenerationAgent {
    private final GeminiReportWriter writer;

    ReportGenerationAgent(GeminiReportWriter writer) {
        this.writer = writer;
    }

    ObjectNode generate(ObjectNode snapshot) {
        ObjectNode report = snapshot.deepCopy();
        if (report.hasNonNull("narrative") || !"REPORT_READY".equals(report.path("stage").asText())
                || !"COMPLETED".equals(report.path("status").asText())
                || !report.path("claims").isArray() || report.path("claims").isEmpty()) {
            return report;
        }
        Set<String> limits = new LinkedHashSet<>();
        boolean canDraft = true;
        for (JsonNode claim : report.path("claims")) {
            if (claim instanceof ObjectNode item) checkScore(item);
            for (JsonNode limit : claim.path("limitations")) {
                if (limit.isTextual() && !limit.asText().isBlank()) limits.add(limit.asText());
            }
            String finding = claim.path("finding").asText();
            if (!"Supported".equals(finding) && !"Contradicted".equals(finding)) canDraft = false;
            if ("SOURCE_ONLY".equals(claim.path("supportBasis").asText())) {
                limits.add("Support comes from the submitted official page alone.");
                canDraft = false;
            }
            if (claim.hasNonNull("searchError") || claim.path("assessmentFailed").asBoolean()) {
                limits.add("Some verification checks were incomplete.");
                canDraft = false;
            }
        }
        ObjectNode narrative = canDraft ? draftOrFallback(report) : fallback(report, "REVIEW_FINDINGS");
        var notes = narrative.putArray("limitations");
        limits.forEach(notes::add);
        report.set("narrative", narrative);
        return report;
    }

    private ObjectNode draftOrFallback(ObjectNode report) {
        try {
            var draft = writer.draft(report);
            if (draft != null && ReportDraftChecks.accepts(report, draft)) {
                ObjectNode result = report.objectNode().put("method", "GEMINI");
                for (String key : new String[]{"verificationSummary", "summaryEvidenceIds",
                        "keyDiscrepancy", "discrepancyEvidenceIds"}) {
                    result.set(key, draft.path(key).deepCopy());
                }
                return result;
            }
            return fallback(report, "DRAFT_REJECTED");
        } catch (VerificationFailure | IllegalArgumentException e) {
            return fallback(report, "DRAFT_UNAVAILABLE");
        }
    }

    private static ObjectNode fallback(ObjectNode report, String reason) {
        ObjectNode result = report.objectNode().put("method", "TEMPLATE").put("reason", reason);
        JsonNode summary = report.path("summary");
        String text = summary.path("conclusion").asText(summary.path("verdict").asText("See claim details."));
        if (report.path("claims").size() == 1) {
            JsonNode claim = report.at("/claims/0");
            text += " " + claim.path("explanation").asText("");
        } else {
            text += " " + summary.path("headline").asText("");
        }
        result.put("verificationSummary", text.strip());
        result.putArray("summaryEvidenceIds");
        result.putNull("keyDiscrepancy");
        result.putArray("discrepancyEvidenceIds");
        return result;
    }

    private static void checkScore(ObjectNode claim) {
        if (!claim.hasNonNull("evidenceScore") && !claim.hasNonNull("scoreBreakdown")) return;
        JsonNode parts = claim.path("scoreBreakdown");
        boolean valid = claim.path("evidenceScore").isInt() && parts.isArray() && parts.size() == 5;
        int total = 0;
        int maximum = 0;
        Set<String> names = new LinkedHashSet<>();
        for (JsonNode part : parts) {
            int points = part.path("points").asInt(-1);
            int limit = part.path("maximum").asInt(-1);
            String name = part.path("factor").asText("").strip();
            if (!part.path("points").isInt() || !part.path("maximum").isInt() || limit < 1 || limit > 100
                    || points < 0 || points > limit || name.isEmpty() || !names.add(name)) valid = false;
            total += points;
            maximum += limit;
        }
        if (!valid || maximum != 100 || total != claim.path("evidenceScore").asInt()) {
            claim.put("scoreIssue", "Score unavailable because the breakdown could not be verified.");
            claim.remove("evidenceScore");
            claim.remove("scoreBreakdown");
        }
    }
}
