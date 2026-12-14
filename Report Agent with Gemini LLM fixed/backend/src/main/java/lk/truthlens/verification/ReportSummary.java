package lk.truthlens.verification;

import java.util.*;

/**
 * Plain-language conclusion for a finished report: what was established, what the official sources only stated
 * themselves, what was contradicted, and what stays open and why.
 */
final class ReportSummary {
    private ReportSummary() {}

    static Map<String, Object> of(List<Map<String, Object>> claims) {
        var established = new ArrayList<Map<String, Object>>();
        var sourceOnly = new ArrayList<Map<String, Object>>();
        var contradicted = new ArrayList<Map<String, Object>>();
        var mixed = new ArrayList<Map<String, Object>>();
        var open = new ArrayList<Map<String, Object>>();
        var outOfDomain = new ArrayList<Map<String, Object>>();
        int notChecked = 0;
        for (var claim : claims) {
            String status = String.valueOf(claim.get("searchStatus"));
            if ("NOT_APPLICABLE".equals(status)) {
                notChecked++;
                var outside = new LinkedHashMap<String, Object>();
                outside.put("claimId", claim.get("id"));
                outside.put("claim", claim.get("text"));
                outside.put("reason", claim.get("explanation"));
                if (String.valueOf(claim.get("explanation")).toLowerCase(Locale.ROOT).contains("sri lanka")) outOfDomain.add(outside);
                continue;
            }
            String finding = String.valueOf(claim.get("finding"));
            var item = new LinkedHashMap<String, Object>();
            item.put("claimId", claim.get("id"));
            item.put("claim", claim.get("text"));
            item.put("reason", claim.get("explanation"));
            switch (finding) {
                case "Supported" -> ("SOURCE_ONLY".equals(claim.get("supportBasis")) ? sourceOnly : established).add(item);
                case "Contradicted" -> contradicted.add(item);
                case "Mixed evidence" -> mixed.add(item);
                default -> {
                    item.put("gap", gap(claim, status, finding));
                    open.add(item);
                }
            }
        }
        var summary = new LinkedHashMap<String, Object>();
        summary.put("established", established);
        summary.put("statedBySourceOnly", sourceOnly);
        summary.put("contradicted", contradicted);
        summary.put("mixed", mixed);
        summary.put("open", open);
        summary.put("notChecked", notChecked);
        summary.put("outOfDomain", outOfDomain);
        int supported = established.size() + sourceOnly.size();
        int resolved = supported + contradicted.size() + mixed.size();
        int eligible = resolved + open.size();
        boolean incomplete = claims.stream().anyMatch(claim -> claim.containsKey("searchError")
            || "SEARCH_FAILED".equals(claim.get("searchStatus")) || Boolean.TRUE.equals(claim.get("assessmentFailed")));
        String verdict;
        if (incomplete) verdict = "Verification incomplete";
        else if (eligible == 0) verdict = claims.isEmpty() ? "No checkable claims" : "Not assessed";
        else if (!mixed.isEmpty() || (supported > 0 && !contradicted.isEmpty())) verdict = "Mixed evidence";
        else if (!open.isEmpty()) verdict = "Insufficient evidence";
        else if (!contradicted.isEmpty()) verdict = "Contradicted";
        else verdict = "Supported";

        summary.put("verdict", verdict);
        summary.put("checkableClaims", eligible);
        summary.put("claimsWithFindings", resolved);
        String coverage = resolved + " of " + eligible + " checkable claims have an evidence-backed finding.";
        if (eligible > 0) {
            int percent = (int) Math.round(100.0 * resolved / eligible);
            summary.put("evidenceCoveragePercent", percent);
            coverage = "Evidence coverage " + percent + "%. " + coverage;
        }
        if (notChecked > 0) coverage += " Excluded from scoring: " + notChecked + ".";
        summary.put("headline", coverage);
        String conclusion = verdict + ".";
        if (supported > 0 && supported == sourceOnly.size())
            conclusion += " All supporting passages come from the submitted official page itself.";
        if (!open.isEmpty()) conclusion += " Unresolved claims: " + open.size() + ".";
        summary.put("conclusion", conclusion);
        summary.put("verifiedNews", "Supported".equals(verdict) && sourceOnly.isEmpty() && notChecked == 0);
        return summary;
    }

    private static String gap(Map<String, Object> claim, String status, String finding) {
        if (claim.containsKey("unreadableCandidate"))
            return "A matching official page was found but could not be read. The available passages do not settle this claim.";
        return switch (status) {
            case "NO_CANDIDATES" -> "The approved sources returned no documents for this claim.";
            case "NO_RELEVANT_PASSAGE" -> "Approved documents were read, but none had a passage on this specific fact.";
            case "SEARCH_FAILED" -> "The sources could not be searched or read.";
            default -> "Not assessed".equals(finding)
                ? "This claim could not be assessed."
                : "Passages were found, but none confirmed or contradicted the specific detail in this claim.";
        };
    }

}
