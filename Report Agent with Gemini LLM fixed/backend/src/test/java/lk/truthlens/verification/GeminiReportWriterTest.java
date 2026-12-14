package lk.truthlens.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.*;

class GeminiReportWriterTest {
    private final ObjectMapper json = new ObjectMapper();

    private JsonNode sample() throws IOException {
        try (var input = getClass().getResourceAsStream("/report/sample-report.json")) {
            assertNotNull(input, "Place sample-report.json in src/test/resources/report/");
            return json.readTree(input);
        }
    }

    @Test
    void offlinePreview() throws IOException {
        String simulatedDraft = """
            {
              "verificationSummary": "The morning record lists 120 households. The later update lists 200.",
              "summaryEvidenceIds": ["C1-E1", "C1-E2"],
              "keyDiscrepancy": "At 10 a.m. the article reports 200 households and the record lists 120.",
              "discrepancyEvidenceIds": ["C1-E1"],
              "limitations": ["One applicable morning record was available."]
            }
            """;
        var request = new AtomicReference<JsonNode>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                request.set(json.readTree(exchange.getRequestBody()));
                var candidate = Map.of("finishReason", "STOP",
                        "content", Map.of("parts", List.of(Map.of("text", simulatedDraft))));
                byte[] reply = json.writeValueAsBytes(Map.of("candidates", List.of(candidate)));
                exchange.sendResponseHeaders(200, reply.length);
                exchange.getResponseBody().write(reply);
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            var endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            var client = new GeminiVerificationClient(json, "offline-test", endpoint);
            var result = new GeminiReportWriter(client).draft(sample());
            assertEquals(json.readTree(simulatedDraft), result);
            assertEquals(ReportPromptBuilder.INSTRUCTIONS,
                    request.get().at("/systemInstruction/parts/0/text").asText());
            var sent = json.readTree(request.get().at("/contents/0/parts/0/text").asText());
            assertEquals("Contradicted", sent.at("/claims/0/finding").asText());
            assertEquals("Context only", sent.at("/claims/0/evidence/1/relationship").asText());
            assertTrue(request.get().at("/generationConfig/responseJsonSchema/properties/verificationSummary").isObject());
            System.out.println("OFFLINE SAMPLE (simulated response)");
            System.out.println(result.toPrettyString());
        } finally {
            server.stop(0);
        }
    }

    // Opt in explicitly. Normal test runs never contact Google.
    @Test
    @EnabledIfSystemProperty(named = "truthlens.liveReport", matches = "true")
    void liveSample() throws IOException {
        var report = sample();
        assertTrue(report.path("sample").asBoolean(), "Use only the fictional sample file.");
        var settings = new Properties();
        Path file = Path.of(".env");
        if (Files.isRegularFile(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                settings.load(reader);
            }
        }
        String key = setting(settings, "GOOGLE_API_KEY", "");
        if (key.isBlank()) {
            key = setting(settings, "GEMINI_API_KEY", "");
        }
        assertFalse(key.isBlank(), "Set GOOGLE_API_KEY in backend/.env or the terminal environment.");
        String model = setting(settings, "GEMINI_MODEL", "gemini-3.5-flash-lite");
        var client = new GeminiVerificationClient(json, key, model);
        var result = new GeminiReportWriter(client).draft(report);
        System.out.println("LIVE GEMINI DRAFT (" + model + ")");
        System.out.println(result.toPrettyString());
    }

    private static String setting(Properties settings, String name, String fallback) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            value = settings.getProperty(name, fallback);
        }
        return value.isBlank() ? fallback : value.strip();
    }
}
