package lk.truthlens.verification;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportPdfServiceTest {
    @Test void producesOnePageAndKeepsBothEvidenceTimes() throws Exception {
        var client = mock(GeminiVerificationClient.class);
        when(client.complete(anyString(), anyMap(), anyString(), any())).thenReturn(ReportGenerationAgentTest.draft());
        var input = ReportGenerationAgentTest.sample();
        var report = new ReportGenerationAgent(new GeminiReportWriter(client)).generate(input);
        var bytes = new ReportPdfService().render(report);
        try (var pdf = Loader.loadPDF(bytes)) {
            assertEquals(1, pdf.getNumberOfPages());
            String text = new PDFTextStripper().getText(pdf);
            assertTrue(text.contains("75/100"));
            assertTrue(text.contains("120 households at 10 a.m."));
            assertTrue(text.contains("200 households at 4 p.m."));
            assertTrue(text.contains("CONTRADICTED"));
        }
        Files.write(Path.of("target/truthlens-sample.pdf"), bytes);
    }

    @Test void unscoredReportStillHasOnePageAndOriginalLink() throws Exception {
        var input = ReportGenerationAgentTest.sample();
        ((ObjectNode)input.at("/claims/0")).remove(java.util.List.of("evidenceScore","scoreBreakdown"));
        ((ObjectNode)input.at("/claims/0/evidence/0")).put("url", "https://www.cbsl.gov.lk/");
        input.put("title", "very long title ".repeat(300));
        try (var pdf = Loader.loadPDF(new ReportPdfService().render(input))) {
            assertEquals(1, pdf.getNumberOfPages());
            assertEquals(1, pdf.getPage(0).getAnnotations().size());
            assertTrue(new PDFTextStripper().getText(pdf).contains("Score unavailable"));
        }
    }
}
