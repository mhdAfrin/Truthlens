package lk.truthlens.verification;

import java.net.URI;
import java.util.*;

final class ReportConfidence {
    private ReportConfidence() {}

    static Map<String, Object> withConfidence(Map<String, Object> claim) {
        var confidence = assess(claim);
        var result = new LinkedHashMap<>(claim);
        result.put("confidence", confidence.level());
        result.put("confidenceReason", confidence.reason());
        return result;
    }

    private static Confidence assess(Map<String, Object> claim) {
        return switch (String.valueOf(claim.get("finding"))) {
            case "Supported" -> citedConfidence(claim, "supportingEvidenceIds");
            case "Contradicted" -> citedConfidence(claim, "contradictingEvidenceIds");
            case "Mixed evidence" -> new Confidence("Low", "Approved sources disagree about this claim.");
            case "Insufficient evidence" -> new Confidence("Low", "The available evidence is too limited to decide.");
            default -> new Confidence("Not assessed", "A finding could not be assessed for this claim.");
        };
    }

    private static Confidence citedConfidence(Map<String, Object> claim, String citationKey) {
        if (claim.containsKey("searchError")) {
            return new Confidence("Low", "The evidence search was incomplete.");
        }

        var publishers = new HashSet<String>();
        if (claim.get(citationKey) instanceof Collection<?> ids
            && claim.get("evidence") instanceof List<?> evidence) {
            for (Object item : evidence) {
                if (!(item instanceof Map<?, ?> passage) || !ids.contains(passage.get("id"))) continue;
                String type = String.valueOf(passage.get("sourceType"));
                boolean directlyRead = (EvidenceRetrieval.OFFICIAL.equals(type)
                    || EvidenceRetrieval.SUBMITTED.equals(type)) && !passage.containsKey("sourceTypeReason");
                if (directlyRead) approvedPublisher(passage.get("url")).ifPresent(publishers::add);
            }
        }
        if (publishers.size() >= 2 && !"SOURCE_ONLY".equals(claim.get("supportBasis"))) {
            return new Confidence("High", "The finding is backed by directly read documents from multiple approved publishers.");
        }
        if (!publishers.isEmpty()) {
            return new Confidence("Moderate", "Direct evidence for this finding comes from one approved publisher.");
        }
        return new Confidence("Low", "The finding has limited evidence. No cited official document was read directly.");
    }

    private static Optional<String> approvedPublisher(Object url) {
        try {
            URI uri = URI.create(String.valueOf(url));
            if (OfficialEvidenceReader.approved(uri)) {
                return Optional.of(uri.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www[.]", ""));
            }
        } catch (IllegalArgumentException ignored) {
            // An invalid link does not contribute to confidence.
        }
        return Optional.empty();
    }

    static String overall(List<Map<String, Object>> claims, boolean failed) {
        var levels = claims.stream()
            .filter(claim -> !"NOT_APPLICABLE".equals(claim.get("searchStatus")))
            .map(claim -> String.valueOf(claim.get("confidence"))).toList();
        if (levels.stream().allMatch("Not assessed"::equals)) return "Not assessed";
        if (failed || levels.contains("Low") || levels.contains("Not assessed")) return "Low";
        return levels.contains("Moderate") ? "Moderate" : "High";
    }

    private record Confidence(String level, String reason) {}
}
