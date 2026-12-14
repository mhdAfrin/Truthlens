package lk.truthlens.verification;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
class TavilyEvidenceSearch {
    private static final String ENDPOINT = "https://api.tavily.com/search";
    /** A candidate document with the passages Tavily itself ranked as most relevant to the query. */
    record Hit(String url, List<String> snippets, double score) {}

    private final String key;
    private final RestClient http;
    private final String depth;

    @Autowired
    TavilyEvidenceSearch(@Value("${TAVILY_API_KEY:}") String key,
                         @Value("${TRUTHLENS_SEARCH_DEPTH:advanced}") String depth) {
        this(key, searchClient(), depth);
    }

    TavilyEvidenceSearch(String key, RestClient http) {
        this(key, http, "advanced");
    }

    TavilyEvidenceSearch(String key, RestClient http, String depth) {
        this.key = key;
        this.http = http;
        this.depth = Set.of("basic", "advanced").contains(depth) ? depth : "advanced";
    }

    /** URLs only, in result order. */
    List<String> search(String terms) {
        return searchHits(terms).stream().map(Hit::url).toList();
    }

    List<Hit> searchHits(String terms) {
        return search(terms, OfficialEvidenceReader.DOMAINS, depth);
    }

    List<Hit> findNewsArticle(String headline) {
        return search(headline, List.of("news.lk"), "advanced");
    }

    private List<Hit> search(String terms, List<String> domains, String searchDepth) {
        if (key.isBlank()) throw new VerificationFailure("Tavily is not configured. Set TAVILY_API_KEY on the backend.");
        String query = terms.replaceAll("[^\\p{L}\\p{M}\\p{N}\\s]", " ").strip().replaceAll("\\s+", " ");
        if (query.isBlank()) return List.of();
        // Tavily accepts up to 400 characters. A full claim sentence searches far better than a keyword string.
        int end = query.offsetByCodePoints(0, Math.min(400, query.codePointCount(0, query.length())));
        var body = Map.of(
            "query", query.substring(0, end),
            "search_depth", searchDepth,
            "auto_parameters", false,
            "max_results", 8,
            "include_domains", domains,
            "include_answer", false,
            "include_raw_content", false
        );
        try {
            var response = http.post().uri(ENDPOINT)
                .headers(headers -> headers.setBearerAuth(key))
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
            if (response == null || !response.path("results").isArray()) {
                throw new VerificationFailure("Tavily returned an unreadable search response.");
            }
            return parse(response);
        } catch (RestClientResponseException error) {
            throw new VerificationFailure(switch (error.getStatusCode().value()) {
                case 401, 403 -> "Tavily rejected the API key. Check TAVILY_API_KEY on the backend.";
                case 429 -> "Tavily's search rate limit was reached. Try again shortly.";
                case 432 -> "Tavily's search credit limit was reached. Check the usage in your Tavily dashboard.";
                default -> "Tavily search failed (HTTP " + error.getStatusCode().value() + ").";
            });
        } catch (RestClientException error) {
            throw new VerificationFailure("Tavily could not be reached or returned an unreadable response.");
        }
    }

    /** Merges duplicate URLs and splits Tavily's "chunk [...] chunk" content into separate snippets. */
    static List<Hit> parse(JsonNode response) {
        var snippets = new LinkedHashMap<String, List<String>>();
        var scores = new HashMap<String, Double>();
        for (var result : response.path("results")) {
            String url = result.path("url").asText();
            if (!OfficialEvidenceReader.approved(url)) continue;
            var list = snippets.computeIfAbsent(url, ignored -> new ArrayList<>());
            for (String chunk : result.path("content").asText().split("\\[\\.\\.\\.\\]")) {
                String text = chunk.strip();
                if (!text.isEmpty() && !list.contains(text)) list.add(text);
            }
            scores.merge(url, result.path("score").asDouble(0), Math::max);
        }
        var hits = new ArrayList<Hit>();
        snippets.forEach((url, list) -> hits.add(new Hit(url, List.copyOf(list), scores.getOrDefault(url, 0.0))));
        return List.copyOf(hits);
    }

    private static RestClient searchClient() {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(12));
        return RestClient.builder().requestFactory(factory).build();
    }
}
