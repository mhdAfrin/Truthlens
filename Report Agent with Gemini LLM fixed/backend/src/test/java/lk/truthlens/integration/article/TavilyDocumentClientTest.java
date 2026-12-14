package lk.truthlens.integration.article;

import java.net.URI;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TavilyDocumentClientTest {
    @Test void acceptsOnlyTheSameRequestedDocument() {
        var original = URI.create("https://news.lk/parliament/story?q=1");
        assertTrue(TavilyDocumentClient.sameDocument(original, URI.create("https://www.news.lk/parliament/story?q=1")));
        assertFalse(TavilyDocumentClient.sameDocument(original, URI.create("https://attacker.com/parliament/story?q=1")));
        assertFalse(TavilyDocumentClient.sameDocument(original, URI.create("https://news.lk/parliament/different?q=1")));
        assertFalse(TavilyDocumentClient.sameDocument(original, URI.create("https://news.lk/parliament/story?q=2")));
    }
}
