package lk.truthlens.verification;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.regex.Pattern;

/** Conservative checks for traceability. These cannot prove the meaning of a sentence. */
final class ReportDraftChecks {
    private static final Pattern NUMBER = Pattern.compile("(?<![\\p{L}\\d])[-+]?\\d+(?:[.,:/-]\\d+)*%?");
    private static final Pattern UNSAFE_TEXT = Pattern.compile("(?i)https?://|www\\.|\\bC[0-9]+-E[0-9]+\\b");

    private ReportDraftChecks() {}

    static boolean accepts(JsonNode report, JsonNode draft) {
        Map<String, JsonNode> sources = new HashMap<>();
        Map<String, JsonNode> owners = new HashMap<>();
        Set<String> decisive = new HashSet<>();
        for (JsonNode claim : report.path("claims")) {
            for (JsonNode source : claim.path("evidence")) {
                String id = source.path("id").asText();
                if (id.isBlank() || sources.put(id, source) != null) return false;
                owners.put(id, claim);
                if (hasId(claim.path("supportingEvidenceIds"), id)
                        || hasId(claim.path("contradictingEvidenceIds"), id)) decisive.add(id);
            }
        }
        String summary = draft.path("verificationSummary").asText("").strip();
        if (summary.isEmpty() || summary.split("\\s+").length > 80 || summary.length() > 650) return false;
        JsonNode refs = draft.path("summaryEvidenceIds");
        StringBuilder facts = new StringBuilder();
        boolean citesFinding = false;
        for (JsonNode ref : refs) {
            String id = ref.asText();
            if (!sources.containsKey(id)) return false;
            citesFinding |= decisive.contains(id);
            facts.append(' ').append(owners.get(id).path("text").asText())
                    .append(' ').append(sources.get(id).path("quote").asText());
        }
        if (!citesFinding || !groundedNumbers(summary, facts.toString())) return false;

        JsonNode discrepancy = draft.path("keyDiscrepancy");
        JsonNode ids = draft.path("discrepancyEvidenceIds");
        if (discrepancy.isNull()) return ids.isEmpty();
        if (ids.isEmpty() || discrepancy.asText().isBlank() || discrepancy.asText().length() > 240) return false;
        JsonNode owner = owners.get(ids.get(0).asText());
        if (owner == null || !"Contradicted".equals(owner.path("finding").asText())) return false;
        StringBuilder evidence = new StringBuilder(owner.path("text").asText());
        for (JsonNode ref : ids) {
            String id = ref.asText();
            if (owners.get(id) != owner || !hasId(owner.path("contradictingEvidenceIds"), id)
                    || !"Contradicts claim".equals(sources.get(id).path("relationship").asText())) return false;
            evidence.append(' ').append(sources.get(id).path("quote").asText());
        }
        return groundedNumbers(discrepancy.asText(), evidence.toString());
    }

    private static boolean hasId(JsonNode ids, String id) {
        for (JsonNode item : ids) if (id.equals(item.asText())) return true;
        return false;
    }

    private static boolean groundedNumbers(String text, String facts) {
        if (UNSAFE_TEXT.matcher(text).find()) return false;
        Set<String> allowed = new HashSet<>();
        NUMBER.matcher(facts).results().forEach(m -> allowed.add(m.group()));
        return NUMBER.matcher(text).results().allMatch(m -> allowed.contains(m.group()));
    }
}
