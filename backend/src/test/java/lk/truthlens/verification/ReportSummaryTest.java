package lk.truthlens.verification;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReportSummaryTest {
    private Map<String,Object> claim(String finding) {
        return Map.of("finding", finding, "searchStatus", "RESULTS_FOUND", "confidence", "Moderate");
    }

    @Test void verdictAndCoverageMeasureDifferentThings() {
        var support = claim("Supported");
        var contradiction = claim("Contradicted");
        var partial = ReportSummary.of(List.of(support, claim("Insufficient evidence")));
        assertEquals("Insufficient evidence", partial.get("verdict"));
        assertEquals(50, partial.get("evidenceCoveragePercent"));
        assertEquals(false, partial.get("verifiedNews"));
        var mixed = ReportSummary.of(List.of(support, contradiction));
        assertEquals("Mixed evidence", mixed.get("verdict"));
        assertEquals(100, mixed.get("evidenceCoveragePercent"));
        assertEquals("Contradicted", ReportSummary.of(List.of(contradiction)).get("verdict"));
        assertEquals("Supported", ReportSummary.of(List.of(support)).get("verdict"));
    }

    @Test void emptyFailedAndSourceOnlyReportsKeepTheirLimits() {
        assertFalse(ReportSummary.of(List.of()).containsKey("evidenceCoveragePercent"));
        var failed = ReportSummary.of(List.of(Map.of("searchStatus","SEARCH_FAILED")));
        assertEquals("Verification incomplete", failed.get("verdict"));
        var single = ReportSummary.of(List.of(Map.of("supportBasis","SOURCE_ONLY","finding","Supported")));
        assertEquals(false, single.get("verifiedNews"));
        assertTrue(single.get("conclusion").toString().contains("submitted official page"));
    }
}
