package lk.truthlens.integration.article;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Fetches a document through Tavily when the direct HTTP reader is unavailable. */
@Component
public class TavilyDocumentClient {
    public record Document(String url, String title, String text) {}
    private final ObjectMapper json;
    private final String key;
    @Value("${truthlens.article.provider-enabled:true}")
    private boolean enabled = true;
    private final ArticleDestinationPolicy destinations;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    public TavilyDocumentClient(ObjectMapper json, @Value("${TAVILY_API_KEY:}") String key,
                                ArticleDestinationPolicy destinations) {
        this.json = json;
        this.key = key;
        this.destinations = destinations;
    }

    public Optional<Document> read(String candidate) {
        if (!enabled || key.isBlank()) return Optional.empty();
        var requested = destinations.parse(candidate);
        destinations.resolve(requested);
        try {
            var body = Map.of("urls", List.of(requested.toString()), "extract_depth", "advanced",
                "format", "text", "timeout", 10);
            var request = HttpRequest.newBuilder(URI.create("https://api.tavily.com/extract"))
                .timeout(Duration.ofSeconds(14)).header("Authorization", "Bearer " + key)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return Optional.empty();
            for (JsonNode item : json.readTree(response.body()).path("results")) {
                var returned = destinations.parse(item.path("url").asText());
                if (!sameDocument(requested, returned)) continue;
                destinations.resolve(returned);
                String text = item.path("raw_content").asText("").strip();
                if (text.length() < 80 || text.length() > 240_000
                    || text.toLowerCase(Locale.ROOT).contains("sucuri_cloudproxy_js")) continue;
                String title = item.path("title").asText("");
                int heading = title.isBlank() ? -1 : text.indexOf(title);
                if (heading >= 0) text = text.substring(heading).strip();
                return Optional.of(new Document(returned.toString(), title, text));
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException | IllegalArgumentException error) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    static boolean sameDocument(URI requested, URI returned) {
        String first = requested.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www[.]", "");
        String second = returned.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www[.]", "");
        return first.equals(second) && Objects.equals(requested.getPath(), returned.getPath())
            && Objects.equals(requested.getQuery(), returned.getQuery());
    }
}
