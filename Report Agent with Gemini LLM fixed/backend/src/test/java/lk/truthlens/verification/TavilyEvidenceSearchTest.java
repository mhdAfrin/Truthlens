package lk.truthlens.verification;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class TavilyEvidenceSearchTest {
    private static final String ENDPOINT = "https://api.tavily.com/search";
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final TavilyEvidenceSearch tavily = new TavilyEvidenceSearch("test-key", builder.build());

    @Test
    void discardsOffListAndSpoofedHostsReturnedByTheProvider() {
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess("""
            {"results":[
            {"url":"https://www.cbsl.gov.lk/history","content":"Record"},
            {"url":"https://en.wikipedia.org/wiki/Bank","content":"Off list"},
            {"url":"https://cbsl.gov.lk.attacker.com/history","content":"Spoof"},
            {"url":"https://other.cbsl.gov.lk/history","content":"Unapproved subdomain"},
            {"url":"https://www.cbsl.gov.lk:8443/history","content":"Unexpected port"},
            {"url":"https://user@news.lk/history","content":"Credentials"},
            {"url":"broken url","content":"Malformed"}]}
            """, MediaType.APPLICATION_JSON));
        assertEquals(List.of("https://www.cbsl.gov.lk/history"), tavily.search("bank history"));
    }

    @Test
    void sendsOneAdvancedSearchRestrictedToTheSixApprovedDomains() {
        server.expect(requestTo(ENDPOINT))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Bearer test-key"))
            .andExpect(content().json("""
                {
                  "query":"Central Bank of Ceylon 1950",
                  "search_depth":"advanced","auto_parameters":false,"max_results":8,
                  "include_domains":["parliament.lk","documents.gov.lk","news.lk","elections.gov.lk",
                                     "cbsl.gov.lk","statistics.gov.lk"],
                  "include_answer":false,"include_raw_content":false
                }
                """))
            .andRespond(withSuccess("""
                {"results":[
                  {"url":"https://www.cbsl.gov.lk/en/node/235","content":"Search snippet"},
                  {"url":"https://www.cbsl.gov.lk/en/node/235","content":"Duplicate"}
                ]}
                """, MediaType.APPLICATION_JSON));

        assertEquals(List.of("https://www.cbsl.gov.lk/en/node/235"), tavily.search("Central Bank of Ceylon, 1950"));
        server.verify();
    }

    @Test
    void treatsAnEmptyResultAsNoEvidenceCandidates() {
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess("{\"results\":[]}", MediaType.APPLICATION_JSON));
        assertTrue(tavily.search("Sri Lanka archives").isEmpty());
        server.verify();
    }

    @Test
    void reportsAnInvalidKeyWithoutLeakingTheProviderResponse() {
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("private provider detail"));
        var failure = assertThrows(VerificationFailure.class, () -> tavily.search("Sri Lanka"));
        assertTrue(failure.getMessage().contains("TAVILY_API_KEY"));
        assertFalse(failure.getMessage().contains("private provider detail"));
        server.verify();
    }
}
