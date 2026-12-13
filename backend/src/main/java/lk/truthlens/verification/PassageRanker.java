package lk.truthlens.verification;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ranks candidate passages against a claim. It replaces the old "count shared words with the search terms"
 * rule. It uses BM25 over the candidate pool, normalises dates, ordinals and simple word endings, gives extra
 * weight to years and figures, and can boost passages that a search engine already ranked as relevant.
 */
final class PassageRanker {
    record Scored(int index, double score) {}

    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern ORDINAL = Pattern.compile("^(\\d+)(st|nd|rd|th)$");
    private static final Pattern NUMBER = Pattern.compile("^\\d[\\d,.]*$");
    private static final Set<String> STOP = Set.of(
        "a", "an", "the", "of", "is", "are", "was", "were", "be", "been", "to", "on", "in", "at", "for", "with", "by",
        "and", "or", "as", "that", "this", "it", "its", "from", "has", "have", "had", "which", "who", "whom", "will",
        "would", "can", "could", "also", "not", "but", "than", "then", "their", "there", "these", "those", "into",
        "over", "under", "after", "before", "about", "said", "says", "say", "new", "per", "his", "her", "he", "she",
        "they", "we", "you", "i", "being", "such", "other", "more", "most", "some", "any", "all", "lk", "sri",
        "lanka", "lankan"
    );
    private static final Map<String, String> MONTHS = Map.ofEntries(
        Map.entry("jan", "january"), Map.entry("feb", "february"), Map.entry("mar", "march"),
        Map.entry("apr", "april"), Map.entry("jun", "june"), Map.entry("jul", "july"),
        Map.entry("aug", "august"), Map.entry("sep", "september"), Map.entry("sept", "september"),
        Map.entry("oct", "october"), Map.entry("nov", "november"), Map.entry("dec", "december")
    );
    private static final String[] SUFFIXES = {"ations", "ation", "ments", "ment", "ings", "ing", "ed", "es", "s"};
    private static final double K1 = 1.2, B = 0.75;

    private PassageRanker() {}

    /** Lower-cased, normalised tokens without stop words. */
    static List<String> tokens(String text) {
        var result = new ArrayList<String>();
        if (text == null) return result;
        Matcher matcher = TOKEN.matcher(TextCleaner.clean(text).toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String token = normalise(matcher.group());
            if (token.length() < 2 && !Character.isDigit(token.charAt(0))) continue;
            if (!token.isEmpty() && !STOP.contains(token)) result.add(token);
        }
        return result;
    }

    static String normalise(String raw) {
        String token = raw;
        Matcher ordinal = ORDINAL.matcher(token);
        if (ordinal.matches()) return ordinal.group(1);
        if (MONTHS.containsKey(token)) return MONTHS.get(token);
        if (Character.isDigit(token.charAt(0))) return token;
        if (token.length() > 5) {
            for (String suffix : SUFFIXES) {
                if (token.endsWith(suffix) && token.length() - suffix.length() >= 4) {
                    return token.substring(0, token.length() - suffix.length());
                }
            }
        }
        return token;
    }

    /** Years and figures in the text. A passage that has a different year than the claim still ranks, but a matching one ranks higher. */
    static Set<String> figures(String text) {
        var figures = new LinkedHashSet<String>();
        for (String token : tokens(text)) {
            if (NUMBER.matcher(token).matches()) figures.add(token.replaceAll("[,.]+$", ""));
        }
        return figures;
    }

    /**
     * @param query     claim text plus search terms
     * @param passages  candidate passage texts (may include the section heading)
     * @param boosts    per-passage 0..1 bonus, for example overlap with a search-engine snippet (may be null)
     * @return passages with a positive score, best first
     */
    static List<Scored> rank(String query, List<String> passages, double[] boosts) {
        var queryTokens = new LinkedHashSet<>(tokens(query));
        var queryFigures = figures(query);
        int n = passages.size();
        if (n == 0 || queryTokens.isEmpty()) return List.of();
        var docs = new ArrayList<List<String>>(n);
        double averageLength = 0;
        var documentFrequency = new HashMap<String, Integer>();
        for (String passage : passages) {
            var tokens = tokens(passage);
            docs.add(tokens);
            averageLength += tokens.size();
            for (String token : new HashSet<>(tokens)) documentFrequency.merge(token, 1, Integer::sum);
        }
        averageLength = Math.max(1, averageLength / n);
        var scored = new ArrayList<Scored>();
        for (int i = 0; i < n; i++) {
            var tokens = docs.get(i);
            var frequency = new HashMap<String, Integer>();
            for (String token : tokens) frequency.merge(token, 1, Integer::sum);
            double score = 0;
            int matched = 0;
            for (String term : queryTokens) {
                int tf = frequency.getOrDefault(term, 0);
                if (tf == 0) continue;
                matched++;
                double idf = Math.log(1 + (n - documentFrequency.getOrDefault(term, 0) + 0.5)
                    / (documentFrequency.getOrDefault(term, 0) + 0.5));
                double weight = queryFigures.contains(term) ? 2.0 : 1.0;
                score += weight * idf * (tf * (K1 + 1)) / (tf + K1 * (1 - B + B * tokens.size() / averageLength));
            }
            // One shared word such as "bank" is not a match. Require two distinct query terms when the query has them.
            if (matched < Math.min(2, queryTokens.size())) continue;
            // Reward covering many different query terms, not repeating one.
            score *= 0.5 + 0.5 * matched / queryTokens.size();
            if (boosts != null && i < boosts.length) score += boosts[i] * 3.0;
            if (score > 0) scored.add(new Scored(i, score));
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed().thenComparingInt(Scored::index));
        return scored;
    }

    /** Share of the passage's tokens that also appear in the snippet (0..1). */
    static double containment(String passage, String snippet) {
        var passageTokens = new HashSet<>(tokens(passage));
        if (passageTokens.size() < 3) return 0;
        var snippetTokens = new HashSet<>(tokens(snippet));
        if (snippetTokens.isEmpty()) return 0;
        long shared = passageTokens.stream().filter(snippetTokens::contains).count();
        return (double) shared / Math.min(passageTokens.size(), snippetTokens.size());
    }

    /** Lower-case text with punctuation removed, keeping every word (including "not" and "no"). */
    static String plain(String text) {
        return text == null ? "" : TextCleaner.clean(text).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").strip();
    }

    /**
     * True when the passage contains the whole claim word for word (ignoring case and punctuation).
     * Words such as "not" are kept, so a negated or edited claim never counts as a copy.
     */
    static boolean containsVerbatim(String passage, String claim) {
        String needle = plain(claim);
        if (needle.split(" ").length < 5) return false;
        return (" " + plain(passage) + " ").contains(" " + needle + " ");
    }
}
