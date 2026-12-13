package lk.truthlens.verification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import lk.truthlens.integration.classifier.DomainClassifierClient;   // ← NEW (Change 1)
import lk.truthlens.model.Submission;
import lk.truthlens.repository.SubmissionRepository;
import org.springframework.stereotype.Service;

@Service
public class VerificationOrchestrator {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(VerificationOrchestrator.class);
    private final ReportGenerationAgent reportAgent;
    private final SubmissionRepository submissions;
    private final ObjectMapper json;
    private final ClaimEvidencePipeline pipeline;
    private final ClaimVerdictService verdictService;
    private final DomainClassifierClient classifier;                  // ← NEW (Change 2)

    public VerificationOrchestrator(
        SubmissionRepository submissions,
        ObjectMapper json,
        ClaimEvidencePipeline pipeline,
        ClaimVerdictService verdictService,
        DomainClassifierClient classifier,
        ReportGenerationAgent reportAgent
    ) {
        this.submissions = submissions;
        this.json = json;
        this.pipeline = pipeline;
        this.verdictService = verdictService;
        this.reportAgent = reportAgent;
        this.classifier = classifier;                                
    }

    public synchronized void preparePending() {
        for (var submission : submissions.findTop10ByStatusOrderByCreatedAtAsc(Submission.Status.PROCESSING)) {
            process(submission);
        }
        for (var submission : submissions.findTop10ByStatusOrderByCreatedAtAsc(Submission.Status.QUEUED)) {
            submission.setStatus(Submission.Status.PROCESSING);
            submission.setReportJson(ReportSnapshotFactory.snapshot(
                submission, json, TextStatistics.measure(submission.getContent()), "EXTRACTING_CLAIMS"
            ));
            submissions.save(submission);
        }
    }

    private void process(Submission submission) {
        try {
           
            var domain = classifier.classify(submission.getContent());
            if (domain.outOfScope()) {
                submission.setStatus(Submission.Status.COMPLETED);
                submission.setReportJson(withDomain(
                    ReportSnapshotFactory.withClaims(submission, json, List.of(), "OUT_OF_SCOPE"), domain));
                submissions.saveAndFlush(submission);
                return;
            }
           

            var claims = pipeline.extract(submission.getContent());
            submission.setReportJson(withDomain(                     
                ReportSnapshotFactory.withClaims(submission, json, claims, "SEARCHING_EVIDENCE"), domain));
            submissions.saveAndFlush(submission);

            pipeline.search(claims, submission.getResolvedUrl() != null ? submission.getResolvedUrl() : submission.getOriginalUrl());
            submission.setReportJson(withDomain(                     
                ReportSnapshotFactory.withClaims(submission, json, claims, "ASSESSING_CLAIMS"), domain));
            submissions.saveAndFlush(submission);

            verdictService.assess(claims);
            boolean searchFailed = claims.stream().anyMatch(claim -> "SEARCH_FAILED".equals(claim.get("searchStatus")) || Boolean.TRUE.equals(claim.get("assessmentFailed")));
            submission.setStatus(searchFailed ? Submission.Status.FAILED : Submission.Status.COMPLETED);
            submission.setReportJson(withDomain(                     
                ReportSnapshotFactory.withClaims(submission, json, claims, searchFailed ? "FAILED" : "REPORT_READY"),
                domain));
            if (searchFailed) {
                submission.setReportJson(withDomain(                 
                    ReportSnapshotFactory.failure(
                        submission, json, claims.stream()
                            .filter(c -> "SEARCH_FAILED".equals(c.get("searchStatus")) || Boolean.TRUE.equals(c.get("assessmentFailed")))
                            .map(c -> String.valueOf(c.getOrDefault("searchError", c.getOrDefault("explanation", "Verification was interrupted."))))
                            .distinct().limit(2).collect(java.util.stream.Collectors.joining(" ")) + " Partial findings are available."),
                    domain));
            } else {
                submission.setReportJson(attachNarrative(submission.getReportJson()));
            }
            submissions.saveAndFlush(submission);
        } catch (RuntimeException error) {                          
            submission.setStatus(Submission.Status.FAILED);
            submission.setReportJson(ReportSnapshotFactory.failure(
                submission, json, error instanceof VerificationFailure ? error.getMessage() : "Verification could not be completed."
            ));
            submissions.saveAndFlush(submission);
        }
    }

    
    private String attachNarrative(String snapshot) {
        try {
            var report = (ObjectNode) json.readTree(snapshot);
            report.put("verifiedAt", java.time.Instant.now().toString());
            return json.writeValueAsString(reportAgent.generate(report));
        } catch (com.fasterxml.jackson.core.JsonProcessingException | RuntimeException ex) {
            LOG.warn("Report narrative unavailable. Keeping original findings ({})", ex.getClass().getSimpleName());
            return snapshot;
        }
    }

    private String withDomain(String reportJson, DomainClassifierClient.Result domain) {
        try {
            var node = (ObjectNode) json.readTree(reportJson);
            var d = node.putObject("domain");
            d.put("decision", domain.decision());
            d.put("reason", domain.reason());
            d.put("method", domain.method());
            return json.writeValueAsString(node);
        } catch (Exception e) {
            return reportJson;
        }
    }
}