package lk.truthlens.verification;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PassageRankerTest {
    private static final List<String> PAGE = List.of(
        "The Central Bank of Sri Lanka is headed by the Governor, who is appointed by the President.",
        "Sri Lanka gained independence from Britain on 4th February 1948.",
        "The Monetary Law Act No. 58 of 1949 provided for the establishment of the Central Bank of Ceylon.",
        "The Bank commenced operations on 28th August 1950.",
        "Central Bank profile: Central Bank Central Bank history of the Central Bank of Sri Lanka.");

    @Test
    void thePassageWithTheDateOutranksProfileTextThatRepeatsTheInstitutionName() {
        var ranked = PassageRanker.rank("The Central Bank of Ceylon began operations on 28 August 1950", PAGE, null);
        assertEquals(3, ranked.get(0).index());
    }

    @Test
    void ordinalsAndMonthAbbreviationsNormaliseToTheSameTokens() {
        assertEquals(PassageRanker.tokens("28th Aug 1950"), PassageRanker.tokens("28 August 1950"));
    }

    @Test
    void aSingleSharedWordIsNotAMatch() {
        assertTrue(PassageRanker.rank("Central Bank opening ceremony", List.of("The bank closed early."), null).isEmpty());
    }

    @Test
    void aSearchSnippetBoostsThePassageItOverlaps() {
        var passages = List.of("Parliament passed the budget in November 2025.", "The budget debate began in November 2025.");
        var plain = PassageRanker.rank("budget November 2025", passages, null);
        var boosted = PassageRanker.rank("budget November 2025", passages, new double[]{0, 1});
        assertEquals(1, boosted.get(0).index());
        assertTrue(boosted.get(0).score() > plain.stream().filter(s -> s.index() == 1).findFirst().orElseThrow().score());
    }
}
