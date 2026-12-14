package lk.truthlens.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class GeminiVerificationClient {
    private final ObjectMapper json;
    private final String key;
    private final URI endpoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

    @org.springframework.beans.factory.annotation.Autowired
    GeminiVerificationClient(ObjectMapper json, @Value("${GOOGLE_API_KEY:${GEMINI_API_KEY:}}") String key,
                             @Value("${GEMINI_MODEL:gemini-3.5-flash-lite}") String model) {
        this(json, key, endpointFor(model));
    }

    GeminiVerificationClient(ObjectMapper json, String key, URI endpoint) {
        this.json = json;
        this.key = key;
        this.endpoint = endpoint;
    }

    private static URI endpointFor(String model) {
        if (!model.matches("gemini-[A-Za-z0-9.-]+")) throw new IllegalArgumentException("Invalid GEMINI_MODEL");
        return URI.create("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent");
    }

    JsonNode complete(String stage, Map<String, Object> schema, String instructions, Object data) {
        if (key.isBlank()) throw new VerificationFailure("Set GOOGLE_API_KEY on the backend and restart it.");
        try {
            var body = Map.of("systemInstruction", Map.of("parts", List.of(Map.of("text", instructions))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", json.writeValueAsString(data))))),
                "generationConfig", Map.of("responseMimeType", "application/json", "responseJsonSchema", schema));
            String task = switch (stage) {
                case "extract_claims" -> "claim extraction";
                case "generate_report" -> "report generation";
                default -> "claim assessment";
            };
            var reply = send(json.writeValueAsString(body), task);
            var candidate = json.readTree(reply.body()).path("candidates").path(0);
            if (!"STOP".equals(candidate.path("finishReason").asText()))
                throw new VerificationFailure("Gemini did not finish " + stage + ".");
            var text = new StringBuilder();
            for (var part : candidate.path("content").path("parts"))
                if (!part.path("thought").asBoolean()) text.append(part.path("text").asText(""));
            var parsed = json.readTree(text.toString());
            if (parsed == null || !parsed.isObject()) throw new VerificationFailure("Gemini returned an empty response.");
            return parsed;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new VerificationFailure("Gemini request interrupted.");
        } catch (java.io.IOException error) {
            throw new VerificationFailure("Gemini timed out or returned an unreadable response.");
        }
    }

    private HttpResponse<String> send(String body, String task) throws java.io.IOException, InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        for (int attempt = 1; ; attempt++) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw new VerificationFailure("Gemini timed out during " + task + ".");
            var request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofNanos(Math.min(remaining, Duration.ofSeconds(20).toNanos())))
                .header("x-goog-api-key", key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var reply = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = reply.statusCode();
            if (status == 200) return reply;
            if (!Set.of(500, 502, 503, 504).contains(status)) {
                String reason = switch (status) {
                    case 401, 403 -> "Check the backend key and model permissions.";
                    case 429 -> "The provider rate or quota limit was reached.";
                    case 404 -> "Check the configured model name.";
                    default -> "The provider rejected the request.";
                };
                throw new VerificationFailure("Gemini returned HTTP " + status + " during " + task + ". " + reason);
            }
            long delay = 500L * attempt;
            var retryAfter = reply.headers().firstValue("Retry-After");
            if (retryAfter.isPresent()) {
                try {
                    long seconds = Long.parseLong(retryAfter.get());
                    delay = seconds >= 0 && seconds <= 3 ? Math.max(delay, seconds * 1000) : Long.MAX_VALUE;
                } catch (NumberFormatException invalid) {
                    delay = Long.MAX_VALUE;
                }
            }
            if (attempt >= 3 || delay > 3000 || System.nanoTime() + Duration.ofMillis(delay).toNanos() >= deadline)
                throw new VerificationFailure("Gemini was temporarily unavailable during " + task + " (HTTP "
                    + status + ", attempts: " + attempt + "). Please submit again later.");
            Thread.sleep(delay);
        }
    }

    static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "properties", properties,
            "required", List.copyOf(properties.keySet()), "additionalProperties", false);
    }

    static Map<String, Object> array(Object items) {
        return Map.of("type", "array", "items", items);
    }

    static Map<String, Object> choices(String... values) {
        return Map.of("type", "string", "enum", List.of(values));
    }
}
