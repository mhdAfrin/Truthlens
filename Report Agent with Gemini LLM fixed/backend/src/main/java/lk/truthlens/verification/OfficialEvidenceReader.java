package lk.truthlens.verification;

import lk.truthlens.integration.article.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

@Component
class OfficialEvidenceReader {
    static final List<String> DOMAINS = List.of(
        "parliament.lk", "documents.gov.lk", "news.lk", "elections.gov.lk", "cbsl.gov.lk", "statistics.gov.lk"
    );
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);

    /** One exact passage from a fetched page. {@code heading} is the section or table header it sits under. */
    record Passage(String excerpt, Integer pdfPage, String heading) {
        Passage(String excerpt, Integer pdfPage) {
            this(excerpt, pdfPage, "");
        }
    }

    /** A passage chosen for a claim, with the text immediately around it so the model can read it in context. */
    record Ranked(Passage passage, double score, String before, String after) {}

    record Document(String url, String title, String date, List<Passage> passages) {
        /** Kept for callers that only have search terms. Ranking is the same as {@link #rank}. */
        List<Passage> relevantPassages(String terms, int limit) {
            return rank(terms, List.of(), limit).stream().map(Ranked::passage).toList();
        }

        /**
         * Ranks this document's passages for a claim. {@code snippets} are search-engine excerpts from the same
         * page; a passage that overlaps one of them is boosted, because the engine already judged it relevant.
         */
        List<Ranked> rank(String query, List<String> snippets, int limit) {
            var texts = new ArrayList<String>(passages.size());
            for (var passage : passages) {
                texts.add(passage.heading().isBlank() ? passage.excerpt() : passage.heading() + " " + passage.excerpt());
            }
            double[] boosts = new double[texts.size()];
            for (int i = 0; i < boosts.length; i++) {
                for (String snippet : snippets) {
                    boosts[i] = Math.max(boosts[i], PassageRanker.containment(passages.get(i).excerpt(), snippet));
                }
            }
            var ranked = new ArrayList<Ranked>();
            for (var scored : PassageRanker.rank(query, texts, boosts)) {
                if (ranked.size() >= limit) break;
                int i = scored.index();
                ranked.add(new Ranked(passages.get(i), scored.score(), neighbour(i - 1), neighbour(i + 1)));
            }
            return ranked;
        }

        String neighbour(int index) {
            if (index < 0 || index >= passages.size()) return "";
            String text = passages.get(index).excerpt();
            return text.length() <= 300 ? text : text.substring(0, 300);
        }
    }

    private final ArticleDestinationPolicy destinations;
    private final ArticleTransport transport;
    private TavilyDocumentClient provider;

    OfficialEvidenceReader(ArticleDestinationPolicy destinations, ArticleTransport transport) {
        this.destinations = destinations;
        this.transport = transport;
    }

    @org.springframework.beans.factory.annotation.Autowired
    OfficialEvidenceReader(ArticleDestinationPolicy destinations, ArticleTransport transport, TavilyDocumentClient provider) {
        this(destinations, transport);
        this.provider = provider;
    }

    static boolean approved(String url) {
        try {
            return approved(URI.create(url));
        } catch (IllegalArgumentException | NullPointerException malformed) {
            return false;
        }
    }

    static boolean approved(URI url) {
        if (url.getUserInfo() != null || !("http".equalsIgnoreCase(url.getScheme()) || "https".equalsIgnoreCase(url.getScheme()))) return false;
        int port = url.getPort();
        if (port != -1 && port != ("https".equalsIgnoreCase(url.getScheme()) ? 443 : 80)) return false;
        return DOMAINS.stream().anyMatch(domain ->
            domain.equalsIgnoreCase(url.getHost()) || ("www." + domain).equalsIgnoreCase(url.getHost())
        );
    }

    Optional<Document> read(String candidate) throws IOException {
        try {
            return readDirect(candidate);
        } catch (IOException error) {
            if (provider == null || !approved(candidate)) throw error;
            var fetched = provider.read(candidate);
            if (fetched.isEmpty()) throw error;
            var item = fetched.get();
            if (!approved(item.url())) return Optional.empty();
            var passages = new ArrayList<Passage>();
            for (String line : item.text().split("\\R+"))
                addPassages(passages, line, null, "Text extracted by Tavily");
            return Optional.of(new Document(item.url(), item.title(), "", passages));
        }
    }

    private Optional<Document> readDirect(String candidate) throws IOException {
        URI url = destinations.parse(candidate);
        String originalUrl = url.toASCIIString();
        long deadline = System.nanoTime() + Duration.ofSeconds(6).toNanos();
        for (int hop = 0; hop <= 3; hop++) {
            if (!approved(url)) return Optional.empty();
            var target = destinations.resolve(url);
            long remaining = Duration.ofNanos(deadline - System.nanoTime()).toMillis();
            var page = transport.getEvidence(target, remaining);
            if (REDIRECTS.contains(page.status())) {
                if (page.location().isBlank()) throw new IOException("Publisher blocked automated retrieval (HTTP " + page.status() + ")");
                if (hop == 3) throw new IOException("Evidence redirect did not resolve");
                url = destinations.parse(url.resolve(page.location()).toString());
                continue;
            }
            if (page.status() < 200 || page.status() >= 300) throw new IOException("Evidence document was unavailable (HTTP " + page.status() + ")");
            var mime = page.contentType().split(";")[0].strip().toLowerCase(Locale.ROOT);
            boolean pdf = "application/pdf".equals(mime) || hasPdfSignature(page.body());
            if (!pdf && !Set.of("text/html", "application/xhtml+xml", "text/plain").contains(mime)) {
                return Optional.empty();
            }
            var document = pdf ? pdf(originalUrl, url, page.body()) : html(originalUrl, url, page);
            return document.passages().isEmpty() ? Optional.empty() : Optional.of(document);
        }
        return Optional.empty();
    }

    private static boolean hasPdfSignature(byte[] bytes) {
        return bytes.length >= 5 && bytes[0] == '%' && bytes[1] == 'P' &&
            bytes[2] == 'D' && bytes[3] == 'F' && bytes[4] == '-';
    }

    private static Document html(String originalUrl, URI url, ArticleTransport.Page page) throws IOException {
        var doc = Jsoup.parse(new ByteArrayInputStream(page.body()), null, url.toString());
        var mainHeading = doc.selectFirst("article h1, main h1, h1");
        var metadata = doc.selectFirst("meta[property=og:title]");
        String headline = mainHeading != null ? mainHeading.text() : metadata != null ? metadata.attr("content") : "";
        doc.select("header, footer, nav, aside, script, style, noscript, [hidden]").remove();
        Element body = doc.selectFirst("[itemprop=articleBody], .article-body, .article-content");
        if (body == null) body = doc.selectFirst("main, article, [role=main]");
        if (body == null) body = doc.body();
        var passages = new ArrayList<Passage>();
        if (!headline.isBlank()) addPassages(passages, headline, null, "Published headline");
        String heading = "";
        for (var block : body.select("p, li, tr, blockquote, h2, h3, h4")) {
            String text = block.text();
            if (block.tagName().matches("h[2-4]")) heading = text.strip();
            String context = heading;
            if (block.tagName().equals("tr")) {
                var table = block.closest("table");
                var header = table == null ? null : table.selectFirst("tr:has(th)");
                if (header != null && header != block) {
                    context = (heading + " " + header.text()).strip();
                }
            }
            addPassages(passages, text, null, context);
        }
        if (passages.size() == (headline.isBlank() ? 0 : 1)) addPassages(passages, body.text(), null, "");
        var publication = doc.selectFirst("meta[property=article:published_time], meta[name=datePublished], meta[name=DC.date.issued], [itemprop=datePublished]");
        String date = publication == null ? "" :
            publication.hasAttr("content") ? publication.attr("content") : publication.attr("datetime");
        return new Document(originalUrl, doc.title().isBlank() ? url.getHost() : doc.title(), date, passages);
    }

    private static Document pdf(String originalUrl, URI url, byte[] bytes) throws IOException {
        try (var pdf = Loader.loadPDF(bytes)) {
            var info = pdf.getDocumentInformation();
            String title = info.getTitle();
            if (title == null || title.isBlank()) title = url.getPath().substring(url.getPath().lastIndexOf('/') + 1);
            if (title.isBlank()) title = url.getHost();
            var passages = new ArrayList<Passage>();
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            for (int page = 1; page <= Math.min(pdf.getNumberOfPages(), 120); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                addPassages(passages, stripper.getText(pdf).replaceAll("\\s+", " ").strip(), page, "");
            }
            return new Document(originalUrl, title, pdfPublicationDate(pdf), passages);
        }
    }

    private static String pdfPublicationDate(org.apache.pdfbox.pdmodel.PDDocument pdf) {
        var metadata = pdf.getDocumentCatalog().getMetadata();
        if (metadata == null) return "";
        try (var stream = metadata.exportXMPMetadata()) {
            var xmp = Jsoup.parse(new ByteArrayInputStream(stream.readNBytes(65_536)),
                null, "", org.jsoup.parser.Parser.xmlParser());
            return xmp.getAllElements().stream().filter(element ->
                "prism:publicationDate".equals(element.tagName())
            ).map(Element::text).findFirst().orElse("");
        } catch (IOException unavailable) {
            return "";
        }
    }

    private static void addPassages(List<Passage> target, String text, Integer page, String heading) {
        if (!text.isBlank() && text.length() <= 900) {
            target.add(new Passage(text.strip(), page, heading));
            return;
        }
        var sentences = java.text.BreakIterator.getSentenceInstance(Locale.ROOT);
        sentences.setText(text);
        for (int start = sentences.first(), end = sentences.next();
             end != java.text.BreakIterator.DONE; start = end, end = sentences.next()) {
            while (end - start > 900) {
                int cut = text.lastIndexOf(' ', start + 900);
                if (cut <= start) cut = text.offsetByCodePoints(start, Math.min(450, text.codePointCount(start, end)));
                target.add(new Passage(text.substring(start, cut).strip(), page, heading));
                start = cut;
            }
            String excerpt = text.substring(start, end).strip();
            if (!excerpt.isEmpty()) target.add(new Passage(excerpt, page, heading));
        }
    }
}
