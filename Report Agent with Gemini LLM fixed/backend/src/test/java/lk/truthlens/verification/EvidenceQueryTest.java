package lk.truthlens.verification;

import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EvidenceQueryTest {
    @Test void ordinalSearchIncludesAQueryWithoutTheAssertedPosition() {
        var queries = EvidenceRetrieval.queries(Map.of(),
            "A person is the 8th Executive President of Sri Lanka.", "President Sri Lanka");
        assertTrue(queries.stream().anyMatch(q -> q.contains("which number") && !q.contains("8th")));
    }
}
