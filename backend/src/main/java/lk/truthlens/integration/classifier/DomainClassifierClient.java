package lk.truthlens.integration.classifier;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class DomainClassifierClient {

    public record Result(String decision, String reason, String method) {
        public boolean outOfScope() { return "OUT_OF_SCOPE".equals(decision); }
    }

    private final ObjectMapper json;
    private final String url;
    private final boolean enabled;
    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3)).build();

    public DomainClassifierClient(
        ObjectMapper json,
        @Value("${truthlens.classifier.url:http://127.0.0.1:8095/classify}") String url,
        @Value("${truthlens.classifier.enabled:false}") boolean enabled
    ) {
        this.json = json;
        this.url = url;
        this.enabled = enabled;
    }

    public Result classify(String text) {
        if (!enabled) return new Result("NOT_CHECKED", "Domain classifier is turned off.", "NONE");
        try {
            var request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(90))   // the Python side may retry on 429/503
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("text", text))))
                .build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return new Result("UNCERTAIN", "Classifier returned HTTP " + response.statusCode() + ".", "ERROR");
            }
            JsonNode body = json.readTree(response.body());
            return new Result(
                body.path("decision").asText("UNCERTAIN"),
                body.path("reason").asText(""),
                body.path("method").asText("")
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result("UNCERTAIN", "Classifier call was interrupted.", "ERROR");
        } catch (Exception e) {
            // Fail open: if the classifier is down, verification still runs
            return new Result("UNCERTAIN", "Classifier service unavailable.", "ERROR");
        }
    }
}