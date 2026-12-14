package lk.truthlens.verification;

import com.fasterxml.jackson.databind.JsonNode;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.*;
import org.springframework.stereotype.Service;

/** A single-page English digest. Each download reads the stored result. */
@Service
public class ReportPdfService {
    public byte[] render(JsonNode report) throws IOException {
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            var page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (var stream = new PDPageContentStream(document, page)) {
                new Layout(page, stream).draw(report);
            }
            document.save(bytes);
            return bytes.toByteArray();
        }
    }

    private static final class Layout {
        private static final Color GREEN = Color.decode("#086F5C");
        private static final Color INK = Color.decode("#192D37");
        private static final Color MUTED = Color.decode("#475E66");
        private static final Color LIGHT = Color.decode("#F2F6F5");
        private static final Color MINT = Color.decode("#D6F7E9");
        private static final Color RED = Color.decode("#AC3735");
        private final PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        private final PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        private final PDPage page;
        private final PDPageContentStream pen;
        private final float height = PDRectangle.A4.getHeight();

        Layout(PDPage page, PDPageContentStream pen) {
            this.page = page;
            this.pen = pen;
        }

        void draw(JsonNode report) throws IOException {
            JsonNode summary = report.path("summary");
            JsonNode narrative = report.path("narrative");
            JsonNode claim = featured(report);
            String id = report.path("id").asText("Unavailable");
            String verdict = summary.path("verdict").asText("Not assessed");
            text(39, 47, 16, true, GREEN, "TruthLens");
            heading(39, 65, "NEWS VERIFICATION REPORT");
            seal(526, 52, 24, GREEN);
            paragraph(39, 94, 264, 1, 9, "Report ID  " + id);
            paragraph(310, 94, 245, 1, 9, "Verified  " + report.path("verifiedAt").asText("Time unavailable"));
            rectangle(39, 107, 517, 1.5f, GREEN);
            heading(39, 131, "VERIFICATION SUMMARY");
            String synopsis = narrative.path("verificationSummary").asText(
                    summary.path("conclusion").asText("See the full report for details."));
            paragraph(39, 150, 516, 5, 10, synopsis);
            rectangle(39, 212, 517, 58, LIGHT);
            paragraph(50, 229, 492, 1, 10, "Article   " + report.path("title").asText("Submitted article"));
            paragraph(50, 246, 492, 2, 9.5f, claim.isMissingNode() ? "No checkable claim."
                    : "Claim " + claim.path("id").asText() + "   " + claim.path("text").asText());

            heading(39, 296, "ARTICLE VERDICT");
            Color tone = "Contradicted".equals(verdict) ? RED : "Supported".equals(verdict) ? GREEN : MUTED;
            rectangle(39, 309, 177, 26, tone == RED ? Color.decode("#FBE8E6") : LIGHT);
            text(47, 326, 10, true, tone, verdict.toUpperCase(Locale.ROOT));
            paragraph(39, 354, 189, 2, 10, "Overall confidence: " + summary.path("confidence").asText("Not assessed"));
            paragraph(39, 381, 194, 1, 9, summary.hasNonNull("evidenceCoveragePercent")
                    ? "Evidence coverage: " + summary.get("evidenceCoveragePercent").asInt() + "%" : "");
            JsonNode score = claim.path("evidenceScore");
            boolean scored = score.isInt() && score.asInt() >= 0 && score.asInt() <= 100
                    && claim.path("scoreBreakdown").size() == 5 && !claim.hasNonNull("scoreIssue");
            if (scored) {
                ring(286, 338, 38, 1, Color.decode("#E4ECEA"));
                ring(286, 338, 38, score.asInt() / 100.0, GREEN);
                String value = score.asText();
                text(286 - width(bold, value, 28) / 2, 348, 28, true, INK, value);
            }
            heading(351, 306, "FEATURED CLAIM");
            paragraph(351, 325, 200, 2, 10, claim.isMissingNode() ? "No claim to display"
                    : "Claim " + claim.path("id").asText() + " - " + claim.path("finding").asText());
            paragraph(351, 352, 201, 1, 9.5f, "Confidence: " + claim.path("confidence").asText("Not assessed"));
            paragraph(351, 370, 201, 1, 9.5f, scored ? "Evidence strength: " + score.asInt() + "/100"
                    : "Score unavailable");

            String mismatch = narrative.path("keyDiscrepancy").asText("");
            rectangle(39, 398, 517, 70, MINT);
            heading(50, 417, mismatch.isBlank() ? "FINDING AND CONTEXT" : "KEY DISCREPANCY");
            paragraph(50, 435, 492, 3, 9.5f, mismatch.isBlank()
                    ? claim.path("explanation").asText(summary.path("conclusion").asText("")) : mismatch);
            heading(39, 493, "EVIDENCE REFERENCES");
            heading(308, 493, "SCORE EXPLANATION");
            references(claim);
            if (scored) {
                int y = 514;
                var parts = new StringJoiner(" + ");
                for (var part : claim.path("scoreBreakdown")) {
                    paragraph(308, y, 247, 1, 9.5f, part.path("factor").asText() + "   "
                            + part.path("points").asInt() + "/" + part.path("maximum").asInt());
                    paragraph(308, y + 11, 247, 1, 8.5f, part.path("reason").asText(""));
                    parts.add(part.path("points").asText());
                    y += 28;
                }
                text(308, 658, 10, true, GREEN, parts + " = " + score.asInt() + "/100");
            } else {
                paragraph(308, 514, 247, 3, 10, claim.path("scoreIssue").asText(
                        "No verified numerical breakdown was supplied for this claim."));
                paragraph(308, 561, 247, 6, 9.5f, claim.path("confidenceReason").asText(""));
            }
            heading(308, 683, "LIMITATIONS");
            var notes = new LinkedHashSet<String>();
            for (var note : narrative.path("limitations")) notes.add(note.asText());
            if (notes.isEmpty()) notes.add(claim.path("confidenceReason").asText("See the full evidence record."));
            paragraph(308, 701, 246, 5, 9, String.join(" ", notes));
            rectangle(39, 763, 517, 1, Color.decode("#C8DCD7"));
            String method = "GEMINI".equals(narrative.path("method").asText())
                    ? "AI-written summary" : "Summary from saved findings";
            text(39, 783, 9, true, GREEN, report.path("sample").asBoolean() ? "FICTIONAL SAMPLE" : method);
            paragraph(39, 799, 470, 2, 8.5f,
                    "This digest highlights one claim. Open the full report for all findings, references and limitations.");
            seal(538, 790, 15, GREEN);
            pen.saveGraphicsState();
            var faded = new org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState();
            faded.setStrokingAlphaConstant(0.055f);
            faded.setNonStrokingAlphaConstant(0.055f);
            pen.setGraphicsStateParameters(faded);
            seal(page.getMediaBox().getWidth() / 2, page.getMediaBox().getHeight() / 2, 90, GREEN);
            pen.restoreGraphicsState();
        }

        private JsonNode featured(JsonNode report) {
            String ref = report.at("/narrative/discrepancyEvidenceIds/0").asText("");
            JsonNode first = report.at("/claims/0");
            JsonNode best = first;
            int rank = 0;
            for (var claim : report.path("claims")) {
                for (var id : claim.path("contradictingEvidenceIds")) {
                    if (!ref.isBlank() && ref.equals(id.asText())) return claim;
                }
                int priority = switch (claim.path("finding").asText()) {
                    case "Contradicted" -> 4;
                    case "Mixed evidence" -> 3;
                    case "Supported" -> 2;
                    case "Insufficient evidence" -> 1;
                    default -> 0;
                };
                if (priority > rank) {
                    best = claim;
                    rank = priority;
                }
            }
            return best;
        }

        private void references(JsonNode claim) throws IOException {
            var ordered = new LinkedHashSet<JsonNode>();
            for (String field : List.of("contradictingEvidenceIds", "supportingEvidenceIds")) {
                for (JsonNode id : claim.path(field)) {
                    for (JsonNode source : claim.path("evidence")) {
                        if (id.equals(source.path("id"))) ordered.add(source);
                    }
                    if (ordered.size() == 1) break;
                }
            }
            for (var source : claim.path("evidence")) ordered.add(source);
            if (ordered.isEmpty()) paragraph(39, 518, 245, 3, 10, "No cited passages are available.");
            int y = 505;
            for (JsonNode item : ordered) {
                if (y > 630) break;
                rectangle(39, y, 252, 116, LIGHT);
                paragraph(48, y + 15, 232, 1, 9.4f, "[" + item.path("id").asText() + "] "
                        + item.path("title").asText("Evidence"));
                paragraph(48, y + 30, 232, 1, 9, item.path("publisher").asText() + "  "
                        + item.path("publicationDate").asText(""));
                paragraph(48, y + 45, 232, 1, 9, item.path("relationship").asText("Context only")
                        + (item.hasNonNull("pdfPage") ? " / p. " + item.get("pdfPage").asText() : "")
                        + " " + item.path("section").asText(""));
                paragraph(48, y + 61, 232, 3, 9, item.path("quote").asText(""));
                sourceLink(y + 105, item.path("url").asText(""));
                y += 124;
            }
        }

        private void sourceLink(int y, String url) throws IOException {
            URI uri;
            try {
                uri = URI.create(url);
                if (uri.getHost() == null || !OfficialEvidenceReader.approved(uri)) {
                    throw new IllegalArgumentException();
                }
            } catch (IllegalArgumentException e) {
                text(48, y, 8.5f, false, MUTED, "Original link unavailable");
                return;
            }
            text(48, y, 8.5f, true, GREEN, "Open original  /  " + uri.getHost());
            var action = new PDActionURI();
            action.setURI(uri.toASCIIString());
            var link = new PDAnnotationLink();
            link.setAction(action);
            var border = new PDBorderStyleDictionary();
            border.setWidth(0);
            link.setBorderStyle(border);
            link.setRectangle(new PDRectangle(48, height - y - 2, 225, 12));
            page.getAnnotations().add(link);
        }

        private void seal(float x, float y, float radius, Color color) throws IOException {
            pen.setStrokingColor(color);
            pen.setLineWidth(radius / 19);
            for (float r : new float[]{radius, radius * .87f}) {
                for (int i = 0; i <= 72; i++) {
                    double angle = i * Math.PI / 36;
                    float px = x + r * (float)Math.cos(angle);
                    float py = height - y + r * (float)Math.sin(angle);
                    if (i == 0) pen.moveTo(px, py);
                    else pen.lineTo(px, py);
                }
                pen.stroke();
            }
            pen.setNonStrokingColor(color);
            pen.moveTo(x, height - y + radius * .61f);
            pen.lineTo(x + radius * .5f, height - y + radius * .39f);
            pen.lineTo(x + radius * .4f, height - y - radius * .3f);
            pen.lineTo(x, height - y - radius * .63f);
            pen.lineTo(x - radius * .4f, height - y - radius * .3f);
            pen.lineTo(x - radius * .5f, height - y + radius * .39f);
            pen.fill();
            pen.setStrokingColor(Color.WHITE);
            pen.setLineWidth(radius * .11f);
            pen.moveTo(x - radius * .25f, height - y);
            pen.lineTo(x - radius * .06f, height - y - radius * .2f);
            pen.lineTo(x + radius * .26f, height - y + radius * .25f);
            pen.stroke();
        }

        private void ring(int x, int y, int radius, double part, Color color) throws IOException {
            if (part <= 0) return;
            pen.setLineWidth(6);
            pen.setStrokingColor(color);
            pen.moveTo(x, height - y + radius);
            for (int i = 1; i <= 120; i++) {
                double angle = i * Math.PI * 2 * part / 120;
                pen.lineTo(x + radius * (float)Math.sin(angle), height - y + radius * (float)Math.cos(angle));
            }
            pen.stroke();
        }

        private void rectangle(float x, float y, float w, float h, Color color) throws IOException {
            pen.setNonStrokingColor(color);
            pen.addRect(x, height - y - h, w, h);
            pen.fill();
        }

        private void heading(float x, float y, String value) throws IOException {
            text(x, y, 10, true, GREEN, value);
        }

        private void text(float x, float y, float size, boolean strong, Color color, String value) throws IOException {
            pen.beginText();
            pen.setFont(strong ? bold : regular, size);
            pen.setNonStrokingColor(color);
            pen.newLineAtOffset(x, height - y);
            pen.showText(value);
            pen.endText();
        }

        private float width(PDFont font, String value, float size) throws IOException {
            return font.getStringWidth(value) * size / 1000;
        }

        // Keep a visible ellipsis on overflow. The complete text stays in the web report.
        private void paragraph(float x, float y, float max, int rows, float size, String value) throws IOException {
            String remaining = value.replaceAll("\\s+", " ").strip();
            for (int row = 0; row < rows && !remaining.isEmpty(); row++) {
                int end = 0;
                float used = 0;
                while (end < remaining.length()) {
                    int next = remaining.offsetByCodePoints(end, 1);
                    float glyph;
                    try {
                        glyph = width(regular, remaining.substring(end, next), size);
                    } catch (IllegalArgumentException unsupported) {
                        throw new IOException("This text needs the browser print layout.", unsupported);
                    }
                    if (used + glyph > max) break;
                    used += glyph;
                    end = next;
                }
                boolean more = end < remaining.length();
                int space = remaining.lastIndexOf(' ', end);
                if (more && space > 0) end = space;
                String line = remaining.substring(0, end).strip();
                if (more && row == rows - 1) {
                    while (width(regular, line + "...", size) > max) line = line.substring(0, line.length() - 1);
                    line = line.strip() + "...";
                }
                text(x, y + row * (size + 2), size, false, INK, line);
                remaining = remaining.substring(end).strip();
            }
        }
    }
}
