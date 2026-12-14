package lk.truthlens.verification;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.util.*;
import lk.truthlens.integration.article.ArticleAddressResolver;
import lk.truthlens.integration.article.ArticleTransport;
import lk.truthlens.repository.SubmissionRepository;
import lk.truthlens.verification.VerificationOrchestrator;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VerificationSubmissionTest {

    static final String STATEMENT = "The Central Bank of Ceylon began operations in Sri Lanka in August 1950.";
    @MockitoBean GeminiVerificationClient model;
    @MockitoBean TavilyEvidenceSearch search;

    @Autowired
    MockMvc mvc;

    @Autowired
    SubmissionRepository records;

    @Autowired
    ObjectMapper json;

    @Autowired
    VerificationOrchestrator workflow;

    @MockitoBean
    ArticleTransport transport;

    @MockitoBean
    ArticleAddressResolver dns;

    MockHttpSession session;
    String header, token;

    @BeforeEach
    void setup() throws Exception {
        records.deleteAll();
        when(dns.resolve(anyString())).thenReturn(new InetAddress[] {
            InetAddress.getByName("93.184.215.14"),
        });
        when(transport.get(any(), anyLong())).thenReturn(
            new ArticleTransport.Page(
                200,
                "",
                "text/html",
                "",
                ("<article><h1>Bank history</h1><p>" + STATEMENT + " This article discusses the history of banking in Sri Lanka.</p></article>").getBytes(java.nio.charset.StandardCharsets.UTF_8)
            )
        );
        var r = mvc.perform(get("/api/auth/csrf")).andReturn();
        session = (MockHttpSession) r.getRequest().getSession(false);
        var j = json.readTree(r.getResponse().getContentAsString());
        header = j.get("headerName").asText();
        token = j.get("token").asText();
    }

    @AfterEach
    void cleanup() {
        records.deleteAll();
    }

    ResultActions send(Object body) throws Exception {
        return mvc.perform(
            post("/api/verifications/url")
                .session(session)
                .header(header, token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body))
        );
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void createsCitedReportThroughBothEndpoints(boolean url) throws Exception {
        String document = "https://www.cbsl.gov.lk/bank-history";
        when(model.complete(eq("extract_claims"), anyMap(), anyString(), any())).thenReturn(
            json.valueToTree(Map.of("claims", List.of(Map.of("passageId","P1","claim",STATEMENT,
                "kind","FACTUAL","scope","SRI_LANKA","searchTerms","Central Bank of Ceylon history")))));
        when(search.searchHits(anyString())).thenReturn(List.of(new TavilyEvidenceSearch.Hit(document,List.of(),1)));
        when(transport.getEvidence(any(), anyLong())).thenReturn(new ArticleTransport.Page(200,"","text/html","",
            ("<article><p>" + STATEMENT + "</p></article>").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        when(model.complete(eq("assess_claims"), anyMap(), anyString(), any())).thenReturn(json.valueToTree(
            Map.of("findings", List.of(Map.of("claimId",1,"finding","Supported","reason","The record dates the opening.",
                "citations",List.of(Map.of("evidenceId","C1-E1","relationship","Supports claim","subject","MATCH",
                "event","MATCH","assertion","MATCH","date","MATCH","number","NOT_IN_CLAIM","reason","The dates agree.")))))));
        when(model.complete(eq("generate_report"), anyMap(), anyString(), any())).thenReturn(json.readTree("""
            {"verificationSummary":"The record confirms that operations began in August 1950.",
             "summaryEvidenceIds":["C1-E1"],"keyDiscrepancy":null,"discrepancyEvidenceIds":[],"limitations":[]}
            """));
        var body = url ? Map.of("url","https://news.org/article") : Map.of("content", STATEMENT);
        var response = mvc.perform(post(url ? "/api/verifications/url" : "/api/verifications").session(session)
            .header(header,token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
            .andExpect(status().isAccepted()).andReturn();
        String id = json.readTree(response.getResponse().getContentAsString()).path("id").asText();
        workflow.preparePending();
        workflow.preparePending();
        mvc.perform(get("/api/verifications/" + id).session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.narrative.method").value("GEMINI"))
            .andExpect(jsonPath("$.verifiedAt").isNotEmpty())
            .andExpect(jsonPath("$.claims[0].evidenceScore").doesNotExist())
            .andExpect(jsonPath("$.summary.verdict").value("Supported"))
            .andExpect(jsonPath("$.summary.evidenceCoveragePercent").value(100))
            .andExpect(jsonPath("$.summary.confidence").value("Moderate"))
            .andExpect(jsonPath("$.claims[0].evidence[0].url").value(document))
            .andExpect(jsonPath("$.claims[0].evidence[0].quote").value(STATEMENT));
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(get("/api/verifications/" + id).session(session).param("format", "pdf"))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Cache-Control", "no-store"));
        }
        mvc.perform(get("/api/verifications/" + id).session(new MockHttpSession()).param("format", "pdf"))
            .andExpect(status().isNotFound());
        verify(model, times(1)).complete(eq("generate_report"), anyMap(), anyString(), any());
    }
}
