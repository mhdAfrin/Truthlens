package lk.truthlens.verification;

import lk.truthlens.integration.article.*;
import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OfficialEvidenceReaderTest {
    private final ArticleDestinationPolicy destinations =
        new ArticleDestinationPolicy(host -> new InetAddress[]{InetAddress.getByName("8.8.8.8")});

    @Test
    void blockedOfficialDocumentCanUseLabelledProviderText() throws Exception {
        var provider = org.mockito.Mockito.mock(TavilyDocumentClient.class);
        String url = "https://news.lk/article";
        String excerpt = "The President was sworn in as the ninth Executive President of Sri Lanka.";
        org.mockito.Mockito.when(provider.read(url)).thenReturn(java.util.Optional.of(
            new TavilyDocumentClient.Document(url, "Appointment", excerpt)));
        var reader = new OfficialEvidenceReader(destinations, (target, time) ->
            new ArticleTransport.Page(307, "", "text/html", "", new byte[0]), provider);
        var doc = reader.read(url).orElseThrow();
        assertEquals(excerpt, doc.passages().get(0).excerpt());
        assertEquals("Text extracted by Tavily", doc.passages().get(0).heading());
    }

    @Test
    void offListRedirectNeverTriggersProviderFallback() throws Exception {
        var provider = org.mockito.Mockito.mock(TavilyDocumentClient.class);
        var reader = new OfficialEvidenceReader(destinations, (target, time) ->
            new ArticleTransport.Page(302, "https://attacker.com/record", "text/html", "", new byte[0]), provider);
        assertTrue(reader.read("https://news.lk/article").isEmpty());
        org.mockito.Mockito.verifyNoInteractions(provider);
    }

    @Test
    void retrievesThePublishedHeadlineAlongsideTheBody() throws Exception {
        var html = "<main><header><h1>Port works approved</h1></header><p>Work begins in March.</p></main>";
        var reader = new OfficialEvidenceReader(destinations, (target, time) ->
            new ArticleTransport.Page(200, "", "text/html", "", html.getBytes(StandardCharsets.UTF_8)));
        var doc = reader.read("https://news.lk/port").orElseThrow();
        assertEquals(List.of("Port works approved", "Work begins in March."),
            doc.passages().stream().map(OfficialEvidenceReader.Passage::excerpt).toList());
    }

    @Test
    void offListCandidateOrRedirectIsNeverFetched() throws Exception {
        var requests = new java.util.ArrayList<String>();
        var reader = new OfficialEvidenceReader(destinations, (target, time) -> {
            requests.add(target.host());
            return new ArticleTransport.Page(302, "https://attacker.com/fake", "", "", new byte[0]);
        });
        assertTrue(reader.read("https://cbsl.gov.lk.attacker.com/fake").isEmpty());
        assertTrue(reader.read("https://unapproved.cbsl.gov.lk/fake").isEmpty());
        assertTrue(reader.read("https://www.cbsl.gov.lk/redirect").isEmpty());
        assertEquals(List.of("www.cbsl.gov.lk"), requests);
    }

    @Test
    void keepsPublishedHtmlPassageAndOriginalApprovedLink() throws Exception {
        var html = """
            <title>Bank record</title><meta property="article:published_time" content="2020-08-28">
            <main><p>The bank began operations in 1950.</p></main>
            """;
        var reader = new OfficialEvidenceReader(destinations, (target, time) ->
            new ArticleTransport.Page(200, "", "text/html", "", html.getBytes(StandardCharsets.UTF_8)));
        var doc = reader.read("https://www.cbsl.gov.lk/record").orElseThrow();
        assertEquals("Bank record", doc.title());
        assertEquals("2020-08-28", doc.date());
        assertEquals("https://www.cbsl.gov.lk/record", doc.url());
        assertEquals("The bank began operations in 1950.", doc.passages().get(0).excerpt());
    }

    @Test
    void submittedOfficialUrlIsCheckedEvenWhenTavilyReturnsNoCandidates() throws Exception {
        String url = "https://www.news.lk/meeting";
        String excerpt = "The Deputy Minister met the High Commissioner.";
        var reader = new OfficialEvidenceReader(destinations, (target, time) ->
            new ArticleTransport.Page(200, "", "text/html", "",
                ("<main><p>" + excerpt + "</p></main>").getBytes(StandardCharsets.UTF_8)));
        var tavily = org.mockito.Mockito.mock(TavilyEvidenceSearch.class);
        org.mockito.Mockito.when(tavily.searchHits("Deputy Minister meeting")).thenReturn(List.of());
        var retrieval = new EvidenceRetrieval(tavily, reader, false);
        var claim = new java.util.LinkedHashMap<String, Object>();
        claim.put("id", 1);
        claim.put("searchStatus", "PENDING");
        claim.put("searchTerms", "Deputy Minister meeting");

        retrieval.search(List.of(claim), url);

        assertEquals("RESULTS_FOUND", claim.get("searchStatus"));
        var sources = (List<?>) claim.get("evidence");
        var source = (java.util.Map<?, ?>) sources.get(0);
        assertEquals("Submitted official article", source.get("sourceType"));
        assertEquals(url, source.get("url"));
        assertEquals(excerpt, source.get("quote"));
    }

    @Test
    void aBlockedSubmittedUrlCannotUseASearchSnippetAsEvidence() {
        String url = "https://www.news.lk/news/meeting";
        String excerpt = "Deputy Minister Arun Hemachandra met the Bangladesh High Commissioner.";
        var reader = new OfficialEvidenceReader(destinations, (target, time) ->
            new ArticleTransport.Page(307, "", "text/html", "", new byte[0]));
        var tavily = org.mockito.Mockito.mock(TavilyEvidenceSearch.class);
        org.mockito.Mockito.when(tavily.searchHits(org.mockito.ArgumentMatchers.anyString()))
            .thenReturn(List.of(new TavilyEvidenceSearch.Hit(url, List.of(excerpt), 1.0)));
        var claim = new java.util.LinkedHashMap<String, Object>();
        claim.put("id", 1);
        claim.put("searchStatus", "PENDING");
        claim.put("text", excerpt);
        claim.put("searchTerms", "Arun Hemachandra Bangladesh High Commissioner");

        new EvidenceRetrieval(tavily, reader, false).search(List.of(claim), url);

        assertEquals("SEARCH_FAILED", claim.get("searchStatus"));
        assertTrue(((List<?>) claim.get("evidence")).isEmpty());
    }

    @Test
    void keepsReadableCandidatesAndReportsTheBlockedApprovedHost() {
        var reader = new OfficialEvidenceReader(destinations, (target, time) -> {
            if (target.host().equals("news.lk")) {
                return new ArticleTransport.Page(307, "", "text/html", "", new byte[0]);
            }
            return new ArticleTransport.Page(200, "", "text/html", "",
                "<main><p>Arun Hemachandra is a member of Parliament.</p></main>".getBytes(StandardCharsets.UTF_8));
        });
        var tavily = org.mockito.Mockito.mock(TavilyEvidenceSearch.class);
        org.mockito.Mockito.when(tavily.searchHits("Arun Hemachandra Bangladesh meeting")).thenReturn(List.of(
            new TavilyEvidenceSearch.Hit("https://news.lk/news/meeting", List.of(), 0.9),
            new TavilyEvidenceSearch.Hit("https://parliament.lk/profile", List.of(), 0.8)
        ));
        var claim = new java.util.LinkedHashMap<String, Object>();
        claim.put("id", 1);
        claim.put("searchStatus", "PENDING");
        claim.put("searchTerms", "Arun Hemachandra Bangladesh meeting");

        new EvidenceRetrieval(tavily, reader, false).search(List.of(claim), null);

        assertEquals("RESULTS_FOUND", claim.get("searchStatus"));
        assertEquals(List.of("news.lk"), claim.get("unreadableSourceHosts"));
        var sources = (List<?>) claim.get("evidence");
        assertEquals(1, sources.size());
        assertEquals("https://parliament.lk/profile", ((java.util.Map<?, ?>) sources.get(0)).get("url"));
    }

    @Test
    void extractsPdfPassageWithPageNumber() throws Exception {
        byte[] bytes;
        try (var pdf = new PDDocument(); var out = new ByteArrayOutputStream()) {
            var page = new PDPage();
            pdf.addPage(new PDPage());
            pdf.addPage(page);
            try (var text = new PDPageContentStream(pdf, page)) {
                text.beginText();
                text.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                text.newLineAtOffset(30, 700);
                text.showText("The bank began operations in 1950.");
                text.endText();
            }
            pdf.save(out);
            bytes = out.toByteArray();
        }
        var reader = new OfficialEvidenceReader(destinations, (target, time) ->
            new ArticleTransport.Page(200, "", "application/pdf", "", bytes));
        var document = reader.read("https://www.cbsl.gov.lk/record.pdf").orElseThrow();
        assertEquals("The bank began operations in 1950.", document.passages().get(0).excerpt());
        assertEquals(2, document.passages().get(0).pdfPage());
    }
}
