package lk.truthlens.verification;

import lk.truthlens.exception.ArticleImportException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Finds the passages that Gemini will compare with each claim.
 *
 * <p>Every claim ends in exactly one of these states, so a report never hides why a claim has no evidence:
 * RESULTS_FOUND, NO_CANDIDATES (the search returned no approved documents), NO_RELEVANT_PASSAGE (documents were
 * read but none had a passage about the claim), or SEARCH_FAILED (nothing could be searched or read).
 */
@Component
class EvidenceRetrieval {
    private static final String DEMO_EXCERPT =
        "The Central Bank of Ceylon was established on 28th August 1950 in terms of the Monetary Law Act No. 58 of 1949.";
    private static final String DEMO_URL = "https://www.cbsl.gov.lk/en/node/235";
    static final String OFFICIAL = "Official document";
    static final String SUBMITTED = "Submitted official article";
    static final int MAX_QUERIES = 3, MAX_DOCUMENTS = 3, MAX_PASSAGES = 8, PER_DOCUMENT = 3, SUBMITTED_PASSAGES = 2;
    /** Outcome of opening one page. status is OK, EMPTY, TIMEOUT, BLOCKED, UNAVAILABLE or UNREADABLE. */
    private record Read(Optional<OfficialEvidenceReader.Document> document, String status) {}

    private record SearchResult(List<TavilyEvidenceSearch.Hit> hits, VerificationFailure failure) {}

    private record Pooled(OfficialEvidenceReader.Document document, int index, String source, String text) {}

    /** State shared by all claims of one verification, so a page opened for one claim is not fetched again. */
    private static final class Run {
        final long deadline;
        final Map<String, Read> reads = new ConcurrentHashMap<>();
        final Map<String, List<TavilyEvidenceSearch.Hit>> searches = new ConcurrentHashMap<>();
        final VerificationTasks requests;

        Run(long deadline, VerificationTasks requests) {
            this.deadline = deadline;
            this.requests = requests;
        }

        boolean expired() {
            return System.nanoTime() >= deadline;
        }
    }

    private final TavilyEvidenceSearch tavily;
    private final OfficialEvidenceReader reader;
    private final boolean demoMode;

    EvidenceRetrieval(TavilyEvidenceSearch tavily, OfficialEvidenceReader reader,
                      @Value("${TRUTHLENS_PRELOADED_EVIDENCE:false}") boolean demoMode) {
        this.tavily = tavily;
        this.reader = reader;
        this.demoMode = demoMode;
    }

    boolean demoMode() {
        return demoMode;
    }

    void search(List<Map<String, Object>> claims, String originalUrl) {
        var pending = claims.stream().filter(claim -> "PENDING".equals(claim.get("searchStatus"))).toList();
        long batches = Math.max(1, (pending.size() + 3L) / 4);
        long seconds = Math.min(180, 20 * batches);
        try (var checks = new VerificationTasks(4); var requests = new VerificationTasks(12)) {
            var run = new Run(System.nanoTime() + Duration.ofSeconds(seconds).toNanos(), requests);
            checks.run(pending, claim -> {
                try {
                    if (run.expired()) throw new VerificationFailure("The evidence search reached its time limit.");
                    retrieve(claim, originalUrl, run);
                } catch (VerificationFailure error) {
                    claim.put("searchStatus", "SEARCH_FAILED");
                    claim.put("searchError", error.getMessage());
                    claim.put("explanation", error.getMessage() + " This claim could not be assessed.");
                }
            });
        }
    }

    private void retrieve(Map<String, Object> claim, String originalUrl, Run run) {
        if (demoMode) {
            demo(claim);
            return;
        }
        String text = string(claim.get("text")), terms = string(claim.get("searchTerms"));
        var queries = new ArrayList<>(queries(claim, text, terms));
        String passage = string(claim.get("originalPassage")).strip();
        boolean headlineSearch = originalUrl == null && passage.length() >= 20 && passage.length() <= 240;
        if (headlineSearch) queries.add(passage);
        var diagnostics = new LinkedHashMap<String, Object>();
        diagnostics.put("queries", queries);

        // 1. Search. One failed query is tolerated if another works.
        var merged = new LinkedHashMap<String, TavilyEvidenceSearch.Hit>();
        VerificationFailure searchFailure = null;
        int failedQueries = 0;
        var results = run.requests.map(java.util.stream.IntStream.range(0, queries.size()).boxed().toList(),
            index -> search(run, queries.get(index), headlineSearch && index == queries.size() - 1));
        for (var result : results) {
            if (result.failure() != null) {
                failedQueries++;
                if (searchFailure == null) searchFailure = result.failure();
            }
            for (var hit : result.hits()) merged.merge(hit.url(), hit, EvidenceRetrieval::combine);
        }
        boolean searchFailed = !queries.isEmpty() && failedQueries == queries.size();
        boolean submittedApproved = originalUrl != null && approved(originalUrl);
        var hits = new ArrayList<TavilyEvidenceSearch.Hit>();
        for (var hit : merged.values()) {
            if (approved(hit.url()) && !(submittedApproved && hit.url().equals(originalUrl))) hits.add(hit);
        }
        String reference = passage.isEmpty() ? text : passage;
        hits.sort(Comparator.comparingDouble((TavilyEvidenceSearch.Hit hit) ->
            hit.score() + 0.5 * headlineOverlap(reference, hit.url())
                + 4 * PassageRanker.containment(reference, String.join(" ", hit.snippets()))).reversed());
        var candidates = new ArrayList<TavilyEvidenceSearch.Hit>();
        var publishers = new HashSet<String>();
        for (var hit : hits) {
            if (candidates.size() == MAX_DOCUMENTS) break;
            String publisher = hostOf(hit.url()).replaceFirst("^www[.]", "");
            if (publishers.add(publisher)) candidates.add(hit);
        }
        for (var hit : hits) {
            if (candidates.size() == MAX_DOCUMENTS) break;
            if (!candidates.contains(hit)) candidates.add(hit);
        }

        // 2. Open the pages. Only directly opened documents can contribute evidence.
        var pool = new ArrayList<Pooled>();
        var snippets = new HashMap<String, List<String>>();
        var unreadable = new LinkedHashSet<String>();
        var pages = new ArrayList<Map<String, Object>>();
        int opened = 0;
        var urls = new ArrayList<>(candidates.stream().map(TavilyEvidenceSearch.Hit::url).toList());
        if (submittedApproved) urls.add(originalUrl);
        var documents = run.requests.map(urls, url -> open(run, url));
        for (int i = 0; i < candidates.size(); i++) {
            var hit = candidates.get(i);
            var read = documents.get(i);
            if (read.document().isEmpty() && headlineOverlap(reference, hit.url()) >= 0.65)
                claim.putIfAbsent("unreadableCandidate", hit.url());
            snippets.put(hit.url(), hit.snippets());
            var page = new LinkedHashMap<String, Object>();
            page.put("url", hit.url());
            page.put("status", read.status());
            if (read.document().isPresent()) {
                opened++;
                var document = read.document().get();
                page.put("passages", document.passages().size());
                addToPool(pool, document, OFFICIAL);
            } else {
                unreadable.add(hostOf(hit.url()));
            }
            pages.add(page);
        }
        if (opened == 0 && !run.expired() && !hits.isEmpty()) {
            var backup = hits.stream().filter(hit -> !candidates.contains(hit)).limit(MAX_DOCUMENTS).toList();
            var reads = run.requests.map(backup, hit -> open(run, hit.url()));
            for (int i = 0; i < backup.size(); i++) {
                var hit = backup.get(i);
                var read = reads.get(i);
                pages.add(Map.of("url", hit.url(), "status", read.status()));
                if (read.document().isPresent()) {
                    opened++;
                    snippets.put(hit.url(), hit.snippets());
                    addToPool(pool, read.document().get(), OFFICIAL);
                } else unreadable.add(hostOf(hit.url()));
            }
        }
        OfficialEvidenceReader.Document submitted = null;
        if (submittedApproved) {
            var read = documents.get(candidates.size());
            var page = new LinkedHashMap<String, Object>();
            page.put("url", originalUrl);
            page.put("status", read.status());
            page.put("submitted", true);
            if (read.document().isPresent()) {
                opened++;
                submitted = read.document().get();
            } else {
                unreadable.add(hostOf(originalUrl));
            }
            pages.add(page);
        }

        // 3. Rank all passages from all documents together, so one profile page cannot crowd out the real record.
        String rankQuery = rankQuery(claim, text, terms);
        var evidence = new ArrayList<Map<String, Object>>();
        var chosen = select(rankQuery, pool, snippets, MAX_PASSAGES, PER_DOCUMENT);
        for (var item : chosen) addEvidence(claim, evidence, item);
        if (submitted != null) {
            var submittedPool = new ArrayList<Pooled>();
            addToPool(submittedPool, submitted, SUBMITTED);
            for (var item : select(rankQuery, submittedPool, Map.of(), SUBMITTED_PASSAGES, SUBMITTED_PASSAGES)) {
                addEvidence(claim, evidence, item);
            }
        }

        diagnostics.put("documentsOpened", opened);
        diagnostics.put("pages", pages);
        diagnostics.put("passagesConsidered", pool.size());
        diagnostics.put("passagesSent", evidence.size());
        claim.put("retrieval", diagnostics);
        claim.put("evidence", evidence);
        if (!unreadable.isEmpty()) claim.put("unreadableSourceHosts", List.copyOf(unreadable));
        if (searchFailed) {
            if (evidence.isEmpty()) throw searchFailure;
            claim.put("searchError", searchFailure.getMessage() + " Only the submitted official article was available.");
        }
        if (evidence.isEmpty()) {
            if (opened == 0 && !unreadable.isEmpty()) {
                throw new VerificationFailure(
                    "No approved candidate could be read. Unreadable sites: " + String.join(", ", unreadable) + ".");
            }
            boolean noCandidates = candidates.isEmpty() && submitted == null;
            claim.put("searchStatus", noCandidates ? "NO_CANDIDATES" : "NO_RELEVANT_PASSAGE");
            claim.put("explanation", noCandidates
                ? "The search of the approved sources returned no documents for this claim, so there is nothing to compare it with."
                : "TruthLens read " + opened + " approved document" + (opened == 1 ? "" : "s")
                    + " but none had a passage about this claim's specific person, event, date or figure.");
            claim.put("finding", "Insufficient evidence");
        } else {
            claim.put("searchStatus", "RESULTS_FOUND");
            claim.put("explanation", "Passages were retrieved. Assessment is pending.");
        }
    }

    /** Claim sentence first (search engines rank full sentences well), then the model's keyword query. */
    static List<String> queries(Map<String, Object> claim, String text, String terms) {
        var ordered = new LinkedHashMap<String, String>();
        var all = new ArrayList<String>();
        all.add(text);
        String neutral = text.replaceAll(
            "(?i)\\b(?:\\d+(?:st|nd|rd|th)|first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)\\b",
            "which number");
        if (!neutral.equals(text)) all.add(neutral.replaceAll("(?i)\\b(is|was|are|were|the|of)\\b", " ")
            .replaceAll("[^\\p{L}\\p{N}\\s]", " ").replaceAll("\\s+", " ").strip());
        if (claim.get("queries") instanceof List<?> extra) {
            for (Object query : extra) all.add(string(query));
        }
        all.add(terms);
        for (String query : all) {
            String clean = query.strip();
            if (!clean.isEmpty()) ordered.putIfAbsent(clean.toLowerCase(Locale.ROOT).replaceAll("\\W+", " ").strip(), clean);
        }
        return ordered.values().stream().limit(MAX_QUERIES).toList();
    }

    private static String rankQuery(Map<String, Object> claim, String text, String terms) {
        var parts = new ArrayList<String>(List.of(text, terms));
        if (claim.get("queries") instanceof List<?> extra) extra.forEach(query -> parts.add(string(query)));
        return String.join(" ", parts);
    }

    static double headlineOverlap(String passage, String link) {
        String path = URI.create(link).getPath();
        if (path == null || path.endsWith("/")) return 0;
        var terms = new HashSet<>(PassageRanker.tokens(passage));
        var slug = new HashSet<>(PassageRanker.tokens(path.substring(path.lastIndexOf('/') + 1)));
        if (terms.size() < 4 || slug.size() < 4) return 0;
        int total = terms.size() + slug.size();
        terms.retainAll(slug);
        return 2.0 * terms.size() / total;
    }

    private SearchResult search(Run run, String query, boolean newsOnly) {
        try {
            return new SearchResult(run.searches.computeIfAbsent((newsOnly ? "news:" : "all:") + query,
                ignored -> newsOnly ? tavily.findNewsArticle(query) : tavily.searchHits(query)), null);
        } catch (VerificationFailure error) {
            return new SearchResult(List.of(), error);
        }
    }

    private Read open(Run run, String link) {
        var cached = run.reads.get(link);
        if (cached != null) return cached;
        if (run.reads.size() >= 60) return openWithRetry(run, link);
        return run.reads.computeIfAbsent(link, url -> openWithRetry(run, url));
    }

    private Read openWithRetry(Run run, String url) {
        if (run.expired()) return new Read(Optional.empty(), "TIMEOUT");
        var result = attempt(url);
        return result;
    }

    private Read attempt(String link) {
        try {
            var document = reader.read(link);
            return new Read(document, document.isPresent() ? "OK" : "EMPTY");
        } catch (IOException | ArticleImportException error) {
            String message = String.valueOf(error.getMessage());
            String status = error instanceof SocketTimeoutException || message.toLowerCase(Locale.ROOT).contains("timed out")
                ? "TIMEOUT"
                : message.contains("blocked automated retrieval") || message.contains("HTTP 403") || message.contains("HTTP 429") ? "BLOCKED"
                : message.contains("HTTP ") ? "UNAVAILABLE" : "UNREADABLE";
            return new Read(Optional.empty(), status);
        }
    }

    private static void addToPool(List<Pooled> pool, OfficialEvidenceReader.Document document, String source) {
        var passages = document.passages();
        for (int i = 0; i < passages.size(); i++) {
            var passage = passages.get(i);
            String text = passage.heading().isBlank() ? passage.excerpt() : passage.heading() + " " + passage.excerpt();
            pool.add(new Pooled(document, i, source, text));
        }
    }

    private static List<Pooled> select(String query, List<Pooled> pool, Map<String, List<String>> snippets,
                                       int limit, int perDocument) {
        if (pool.isEmpty()) return List.of();
        var texts = new ArrayList<String>(pool.size());
        double[] boosts = new double[pool.size()];
        for (int i = 0; i < pool.size(); i++) {
            var item = pool.get(i);
            texts.add(item.text());
            for (String snippet : snippets.getOrDefault(item.document().url(), List.of())) {
                boosts[i] = Math.max(boosts[i],
                    PassageRanker.containment(item.document().passages().get(item.index()).excerpt(), snippet));
            }
        }
        var ranked = PassageRanker.rank(query, texts, boosts);
        var chosen = new ArrayList<Pooled>();
        var perUrl = new HashMap<String, Integer>();
        var skipped = new ArrayList<Pooled>();
        var seenText = new HashSet<String>();
        for (var scored : ranked) {
            var item = pool.get(scored.index());
            String excerpt = item.document().passages().get(item.index()).excerpt();
            if (!seenText.add(excerpt)) continue;
            if (chosen.size() >= limit) break;
            int used = perUrl.merge(item.document().url(), 1, Integer::sum);
            if (used <= perDocument) chosen.add(item);
            else skipped.add(item);
        }
        for (var item : skipped) {
            if (chosen.size() >= limit) break;
            chosen.add(item);
        }
        return chosen;
    }

    private void demo(Map<String, Object> claim) {
        String topic = (string(claim.get("searchTerms")) + " " + string(claim.get("text"))).toLowerCase(Locale.ROOT);
        var evidence = new ArrayList<Map<String, Object>>();
        if (topic.contains("central bank") || topic.contains("cbsl")) {
            var document = new OfficialEvidenceReader.Document(DEMO_URL, "History of Currency in Sri Lanka",
                "", List.of(new OfficialEvidenceReader.Passage(DEMO_EXCERPT, null)));
            var pool = new ArrayList<Pooled>();
            addToPool(pool, document, OFFICIAL);
            addEvidence(claim, evidence, pool.get(0));
        }
        claim.put("evidence", evidence);
        claim.put("searchStatus", evidence.isEmpty() ? "NO_RELEVANT_PASSAGE" : "RESULTS_FOUND");
        claim.put("explanation", evidence.isEmpty()
            ? "No usable passages were found in the approved sources for this claim."
            : "Passages were retrieved. Assessment is pending.");
        if (evidence.isEmpty()) claim.put("finding", "Insufficient evidence");
    }

    private static void addEvidence(Map<String, Object> claim, List<Map<String, Object>> evidence, Pooled item) {
        var document = item.document();
        var passage = document.passages().get(item.index());
        var source = new LinkedHashMap<String, Object>();
        source.put("id", "C" + claim.get("id") + "-E" + (evidence.size() + 1));
        source.put("url", document.url());
        source.put("title", document.title());
        source.put("publisher", hostOf(document.url()));
        source.put("publicationDate", document.date());
        source.put("quote", passage.excerpt());
        source.put("sourceType", item.source());
        source.put("relationship", "Context only");
        if (passage.heading().equals("Text extracted by Tavily")) {
            source.put("sourceTypeReason", "Tavily extracted this official document because the direct reader could not access it. The provider's redirect chain is unavailable.");
        }
        if (passage.pdfPage() != null) source.put("pdfPage", passage.pdfPage());
        if (!passage.heading().isBlank()) source.put("section", passage.heading());
        String before = document.neighbour(item.index() - 1), after = document.neighbour(item.index() + 1);
        if (!before.isBlank()) source.put("contextBefore", before);
        if (!after.isBlank()) source.put("contextAfter", after);
        evidence.add(source);
    }

    private static TavilyEvidenceSearch.Hit combine(TavilyEvidenceSearch.Hit a, TavilyEvidenceSearch.Hit b) {
        var snippets = new ArrayList<>(a.snippets());
        for (String snippet : b.snippets()) if (!snippets.contains(snippet)) snippets.add(snippet);
        return new TavilyEvidenceSearch.Hit(a.url(), List.copyOf(snippets), Math.max(a.score(), b.score()));
    }

    private static boolean approved(String link) {
        try {
            return OfficialEvidenceReader.approved(URI.create(link));
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private static String hostOf(String link) {
        try {
            String host = URI.create(link).getHost();
            return host == null ? link : host;
        } catch (IllegalArgumentException malformed) {
            return link;
        }
    }

    private static String string(Object value) {
        return value == null ? "" : value.toString();
    }
}
