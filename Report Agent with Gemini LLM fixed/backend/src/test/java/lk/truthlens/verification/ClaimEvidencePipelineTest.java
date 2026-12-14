package lk.truthlens.verification;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClaimEvidencePipelineTest {
    private final ObjectMapper json = new ObjectMapper();
    private final GeminiVerificationClient gemini = mock(GeminiVerificationClient.class);
    private final ClaimEvidencePipeline pipeline = new ClaimEvidencePipeline(gemini, mock(EvidenceRetrieval.class));

    @Test
    void attributionAndPredictionKeepTheSameOriginalPassageButDifferentIds() throws Exception {
        String passage = "In Colombo, Perera said she thinks fuel may run short next week.";
        when(gemini.complete(eq("extract_claims"), anyMap(), anyString(), any())).thenReturn(json.readTree("""
            {"claims":[
              {"claim":"In Colombo, Perera said fuel may run short next week.","kind":"ATTRIBUTION",
               "scope":"SRI_LANKA","passageId":"P1","searchTerms":"Perera Colombo fuel"},
              {"claim":"Fuel may run short next week.","kind":"PREDICTION",
               "scope":"SRI_LANKA","passageId":"P1","searchTerms":""}
            ]}
            """.formatted(passage, passage)));

        var claims = pipeline.extract(passage);
        assertEquals(2, claims.size());
        assertEquals(1, claims.get(0).get("id"));
        assertEquals(2, claims.get(1).get("id"));
        assertEquals("Attribution", claims.get(0).get("claimType"));
        assertEquals("PENDING", claims.get(0).get("searchStatus"));
        assertEquals("Prediction", claims.get(1).get("claimType"));
        assertEquals("NOT_APPLICABLE", claims.get(1).get("searchStatus"));
        assertEquals(passage, claims.get(1).get("originalPassage"));
    }

    @Test
    void rejectsInventedPassageId() throws Exception {
        when(gemini.complete(eq("extract_claims"), anyMap(), anyString(), any())).thenReturn(json.readTree("""
            {"claims":[{"claim":"Invented text","passageId":"P99","kind":"FACTUAL",
              "scope":"SRI_LANKA","searchTerms":"Colombo"}]}
            """));

        assertThrows(VerificationFailure.class, () -> pipeline.extract("Original article about Colombo."));
    }

    @Test
    void modelSelectsAPassageAndTheReportKeepsItsExactTextAndOffsets() throws Exception {
        String first = "A first paragraph introduces the history of the Central Bank of Ceylon and the purpose of the article.";
        String second = "The bank’s founder\u00a0began work in 1950.";
        String article = first + "\r\n\r\n  " + second + "  ";
        when(gemini.complete(eq("extract_claims"), anyMap(), anyString(), any())).thenReturn(json.readTree("""
            {"claims":[{"claim":"The founder began work in 1950.","passageId":"P2","kind":"FACTUAL",
              "scope":"SRI_LANKA","searchTerms":"Central Bank of Ceylon founder 1950"}]}
            """));

        var claim = pipeline.extract(article).get(0);
        int start = (int) claim.get("startOffset");
        int end = (int) claim.get("endOffset");
        assertEquals(second, claim.get("originalPassage"));
        assertEquals(second, article.substring(start, end));
    }

    @Test
    void foreignClaimIsVisibleButIneligibleForSearch() throws Exception {
        String passage = "Paris is the capital of France.";
        when(gemini.complete(eq("extract_claims"), anyMap(), anyString(), any())).thenReturn(json.readTree("""
            {"claims":[{"claim":"%s","passageId":"P1","kind":"FACTUAL",
              "scope":"OUTSIDE_SCOPE","searchTerms":""}]}
            """.formatted(passage)));

        var claim = pipeline.extract(passage).get(0);
        assertEquals("Not assessed", claim.get("finding"));
        assertEquals("NOT_APPLICABLE", claim.get("searchStatus"));
        assertTrue(claim.get("explanation").toString().contains("outside"));
    }
}
