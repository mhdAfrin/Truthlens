package lk.truthlens.verification;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import lk.truthlens.integration.article.FacebookPostExtractor;
import lk.truthlens.model.Submission;

public final class ReportSnapshotFactory {

    public static String initialSnapshot(Submission row, ObjectMapper json) {
        return snapshot(row, json, Map.of(), "RECEIVED");
    }

    public static String snapshot(
        Submission row,
        ObjectMapper json,
        Map<String, Integer> metrics,
        String stage
    ) {
        var passage = Map.of(
            "id",
            1,
            "text",
            row.getContent(),
            "finding",
            "Not assessed",
            "explanation",
            "This submission has not been fact-checked. No evidence has been retrieved or assessed.",
            "support",
            List.of(),
            "against",
            List.of(),
            "context",
            "Source dates, conflicts and confidence are unavailable until evidence verification is performed.",
            "confidence",
            "Not assessed"
        );
        var report = new LinkedHashMap<String, Object>();
        report.put("id", row.getId());
        report.put("title", row.getTitle());
        report.put("content", row.getContent());
        report.put("date", row.getCreatedAt());
        report.put("sample", false);
        report.put("inputType", row.getInputType());
        if (row.getOriginalUrl() != null) {
            report.put("originalUrl", row.getOriginalUrl());
            report.put("resolvedUrl", row.getResolvedUrl());
            if (FacebookPostExtractor.facebook(row.getResolvedUrl())) report.put(
                "extractionNote",
                FacebookPostExtractor.NOTE
            );
        }
        report.put("stored", true);
        report.put("accountOwned", row.getOwnerId() != null);
        report.put("status", row.getStatus());
        report.put("stage", stage);
        if (!metrics.isEmpty()) report.put("textMetrics", metrics);
        report.put("claims", List.of(passage));
        try {
            return json.writeValueAsString(report);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Unable to prepare report", e);
        }
    }

    public static String withClaims(Submission row, ObjectMapper json, List<Map<String,Object>> claims, String stage) {
        try {
            var report = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(snapshot(row, json, TextStatistics.measure(row.getContent()), stage));
            var assessed = claims.stream().map(ReportConfidence::withConfidence).toList();
            report.set("claims", json.valueToTree(assessed));
            if (stage.equals("REPORT_READY") || stage.equals("FAILED") || stage.equals("OUT_OF_SCOPE")) {
                var summary = ReportSummary.of(assessed);
                summary.put("confidence", ReportConfidence.overall(assessed, stage.equals("FAILED")));
                if (stage.equals("FAILED")) {
                    summary.put("verdict", "Verification incomplete");
                    summary.put("verifiedNews", false);
                    summary.put("conclusion", "Verification incomplete. Review the available findings below.");
                }
                if (stage.equals("OUT_OF_SCOPE")) {
                    summary.put("verdict", "Not assessed");
                    summary.put("conclusion", "Not assessed. The article is outside the verification scope.");
                }
                report.set("summary", json.valueToTree(summary));
            }
            report.put("evidenceMethod", "Gemini assessment using passages retrieved from approved Sri Lankan official sources.");
            return json.writeValueAsString(report);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Could not save claim report", e);
        }
    }

    public static String failure(Submission row, ObjectMapper json, String error) {
        try {
            var report = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(row.getReportJson());
            if (!report.has("summary")) {
                boolean extracting = "EXTRACTING_CLAIMS".equals(report.path("stage").asText());
                if (extracting) report.putArray("claims");
                List<Map<String,Object>> claims = json.convertValue(report.path("claims"),
                    new com.fasterxml.jackson.core.type.TypeReference<List<Map<String,Object>>>() {});
                var summary = ReportSummary.of(claims);
                summary.put("verdict", "Verification incomplete");
                summary.put("verifiedNews", false);
                summary.put("confidence", ReportConfidence.overall(claims, true));
                summary.put("conclusion", "Verification incomplete. " + error);
                report.set("summary", json.valueToTree(summary));
            }
            report.put("status", "FAILED");
            report.put("stage", "FAILED");
            report.put("error", error);
            return json.writeValueAsString(report);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Could not save partial report", e);
        }
    }

    private ReportSnapshotFactory() {}
}
