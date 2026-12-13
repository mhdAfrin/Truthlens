package lk.truthlens.verification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GeminiRetryTest {
    @Test void transientOverloadRecovers() throws Exception { check(503, 1, 2, true); }
    @Test void persistentOverloadStops() throws Exception { check(503, 4, 3, false); }
    @Test void rejectedKeyIsNotRetried() throws Exception { check(403, 4, 1, false); }
    @Test void quotaIsNotRetried() throws Exception { check(429, 4, 1, false); }

    private void check(int code, int failures, int expectedCalls, boolean succeeds) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new AtomicInteger();
        server.createContext("/", exchange -> {
            boolean fail = calls.incrementAndGet() <= failures;
            byte[] body = (fail ? "{}" : """
                {"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"{}"}]}}]}
                """).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(fail ? code : 200, body.length);
            try (var stream = exchange.getResponseBody()) { stream.write(body); }
        });
        server.start();
        try {
            var client = new GeminiVerificationClient(new ObjectMapper(), "test",
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
            if (succeeds) assertTrue(client.complete("assess_claims", Map.of(), "test", Map.of()).isObject());
            else assertTrue(assertThrows(VerificationFailure.class,
                () -> client.complete("assess_claims", Map.of(), "test", Map.of())).getMessage().contains(Integer.toString(code)));
            assertEquals(expectedCalls, calls.get());
        } finally { server.stop(0); }
    }
}
