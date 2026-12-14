import { NarrativePanel, ScoreDetails } from "./ReportNarrative";
import { statusLabels } from "./historyApi";
import { useEffect, useState } from "react";
import {
  ArrowLeft,
  ArrowUpRight,
  Bookmark,
  ChevronDown,
  Download,
  Globe,
  Info,
  Printer,
  Scale,
  ShieldCheck,
} from "lucide-react";
import { go } from "./navigation";
import type { EvidenceSource, Finding, SummaryItem, VerificationReport } from "./types";
import { Badge, Note } from "./UI";
function EvidenceCard({ source }: { source: EvidenceSource }) {
  return (
    <div className="evidence-card">
      <span className="eyebrow">{source.sourceType || "Unknown"} · {source.relationship}</span>
      <h3>
        {/^https?:\/\//i.test(source.url) ? (
          <a href={source.url} target="_blank" rel="noreferrer">{source.title || source.url} ↗</a>
        ) : source.title}
      </h3>
      {source.quote ? <blockquote>“{source.quote}”</blockquote> : <p>{source.snippet}</p>}
      <small>
        {source.publisher || "Unknown"} · Publication date: {source.publicationDate || "Unavailable"}
        {source.pdfPage && <> · PDF page {source.pdfPage}</>}
      </small>
      {source.section && <small>Section: {source.section}</small>}
      {source.assessmentReason && <p>{source.assessmentReason}</p>}
      {source.sourceTypeReason && <p className="fine-print">{source.sourceTypeReason}</p>}
    </div>
  );
}

const findingLabels: Finding[] = [
  "Supported", "Contradicted", "Mixed evidence", "Insufficient evidence", "Not assessed",
];

function FindingSummary({ claims }: { claims: VerificationReport["claims"] }) {
  return (
    <ul className="finding-summary" aria-label="Claim findings summary">
      {findingLabels.map((finding) => {
        const count = claims.filter((claim) =>
          claim.finding === finding || (finding === "Mixed evidence" && claim.finding === "Mixed"),
        ).length;
        return <li key={finding}><Badge finding={finding} /> <strong>{count}</strong></li>;
      })}
    </ul>
  );
}

function SummaryList({ title, items, showGap }: { title: string; items: SummaryItem[]; showGap?: boolean }) {
  if (!items.length) return null;
  return (
    <section>
      <h3>{title} <span>{items.length}</span></h3>
      <ul>
        {items.map((item) => (
          <li key={item.claimId}>
            {item.claim}
            <small> {showGap ? item.gap : item.reason}</small>
          </li>
        ))}
      </ul>
    </section>
  );
}

function KeyFindings({ summary }: { summary: NonNullable<VerificationReport["summary"]> }) {
  return (
    <div className="panel key-findings" aria-label="Key findings and gaps">
      <span className="eyebrow">WHAT THIS REPORT ESTABLISHED</span>
      {summary.verifiedNews && <p><strong>✓ Verified news</strong></p>}
      {summary.conclusion && <p><strong>{summary.conclusion}</strong></p>}
      {summary.confidence && <p><strong>Overall evidence confidence</strong> · {summary.confidence}</p>}
      {summary.headline && !summary.headline.startsWith("0 of 0") && <p><strong>{summary.headline}</strong></p>}
      <SummaryList title="Confirmed by official sources" items={summary.established} />
      <SummaryList title="Confirmed by the submitted official page only" items={summary.statedBySourceOnly} />
      <SummaryList title="Contradicted" items={summary.contradicted} />
      <SummaryList title="Mixed evidence" items={summary.mixed} />
      <SummaryList title="Still open, and why" items={summary.open} showGap />
      <SummaryList title="Outside the approved sources (not about Sri Lanka)" items={summary.outOfDomain ?? []} />
    </div>
  );
}

const readStatus: Record<string, string> = {
  OK: "opened", EMPTY: "opened but had no readable text", TIMEOUT: "timed out", BLOCKED: "blocked access",
  UNAVAILABLE: "unavailable", UNREADABLE: "could not be read",
};

function SearchDiagnostics({ claim }: { claim: VerificationReport["claims"][number] }) {
  const info = claim.retrieval;
  if (!info) return null;
  return (
    <details className="search-diagnostics">
      <summary>How TruthLens searched for this claim</summary>
      <p className="fine-print">
        {info.documentsOpened ?? 0} approved document(s) opened · {info.passagesConsidered ?? 0} passages compared ·{" "}
        {info.passagesSent ?? 0} passages checked{info.widerSearch ? " · a second, wider search was run" : ""}
      </p>
      {!!info.queries?.length && (
        <ul className="fine-print">{info.queries.map((query) => <li key={query}>Searched: {query}</li>)}</ul>
      )}
      {!!info.pages?.length && (
        <ul className="fine-print">
          {info.pages.map((page) => (
            <li key={page.url}>
              {page.url} — {readStatus[page.status] || page.status}
              {page.fallback ? " (search excerpt used instead)" : ""}{page.submitted ? " (submitted page)" : ""}
            </li>
          ))}
        </ul>
      )}
    </details>
  );
}

function contextFacts(claim: VerificationReport["claims"][number], sample: boolean) {
  const evidence = claim.evidence ?? [];
  const dates = evidence.map((source) => source.publicationDate).filter(Boolean).sort();
  const supports = evidence.some((source) => source.relationship === "Supports claim");
  const contradicts = evidence.some((source) => source.relationship === "Contradicts claim");
  return {
    published: sample ? "Unavailable" : dates.length ? dates[dates.length - 1] : "Unavailable",
    period: sample ? "Fictional October scheme"
      : dates.length ? (dates[0] === dates[dates.length - 1] ? dates[0] : `${dates[0]} to ${dates[dates.length - 1]}`)
        : "No dated evidence",
    conflict: sample ? "Not assessed"
      : supports && contradicts ? "Supporting and contradicting passages found"
        : contradicts ? "Evidence conflicts with the claim"
          : supports ? "No conflicting passage found"
            : evidence.length ? "Passages found, none confirm or conflict" : "No evidence to compare",
  };
}

export function ReportPage({
  report,
  saved,
  toggleSaved,
}: {
  report: VerificationReport;
  saved: boolean;
  toggleSaved: () => void;
}) {
  const [pdfBusy, setPdfBusy] = useState(false);
  const [pdfError, setPdfError] = useState("");
  const [index, setIndex] = useState(0),
    [tab, setTab] = useState("Overview");
  useEffect(() => {
    setPdfError("");
    setIndex(0);
    setTab("Overview");
  }, [report.id]);
  const claim = report.claims[index];
  const sample = report.sample;
  const evidence = claim?.evidence ?? [];
  const failedClaims = report.claims.flatMap((item, position) =>
    item.searchError || item.assessmentFailed ? [{ item, position }] : [],
  );
  const sources = Array.from(new Map(evidence.map((source) => [source.url, source])).values());
  const evidenceGroups = [
    { title: "Supporting evidence", relation: "Supports claim", style: "support", passages: claim?.support ?? [] },
    { title: "Contradicting evidence", relation: "Contradicts claim", style: "against", passages: claim?.against ?? [] },
    { title: "Contextual sources", relation: "Context only", style: "context", passages: [] },
  ];
  async function downloadSummary() {
    setPdfBusy(true);
    setPdfError("");
    try {
      const response = await fetch("/api/verifications/" + encodeURIComponent(report.id) + "?format=pdf", {
        credentials: "same-origin", cache: "no-store",
      });
      if (!response.ok || !response.headers.get("content-type")?.startsWith("application/pdf")) {
        setPdfError(response.status === 422
          ? "The summary PDF supports English text. Use Print / PDF for other scripts."
          : "Summary PDF unavailable. Reopen this report in its original session or use Print / PDF.");
        return;
      }
      const url = URL.createObjectURL(await response.blob());
      const link = document.createElement("a");
      link.href = url;
      link.download = "TruthLens-" + report.id + ".pdf";
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(url), 30000);
    } catch {
      setPdfError("Could not download the PDF. Check your connection or use Print / PDF.");
    } finally {
      setPdfBusy(false);
    }
  }
  function download() {
    const url = URL.createObjectURL(
      new Blob([JSON.stringify(report, null, 2)], { type: "application/json" }),
    );
    const a = document.createElement("a");
    a.href = url;
    a.download = report.id + ".json";
    a.click();
    URL.revokeObjectURL(url);
  }
  return (
    <div className="page-container report-page">
      <div className="report-toolbar">
        <button
          className="text-button"
          onClick={() => go(!report.stored || report.accountOwned === false ? "verify" : "library")}
        >
          <ArrowLeft size={16} />
          {!report.stored || report.accountOwned === false ? "New verification" : "Back to history"}
        </button>
        <div>
          {!report.stored && (
            <button className="button quiet" onClick={toggleSaved} aria-pressed={saved}>
              <Bookmark size={15} fill={saved ? "currentColor" : "none"} />
              {saved ? "Bookmarked this session" : "Bookmark this session"}
            </button>
          )}
          {report.stored && report.status === "COMPLETED" && report.stage === "REPORT_READY" && (
            <button className="button quiet" disabled={pdfBusy} onClick={downloadSummary}>
              <Download size={15} />
              {pdfBusy ? "Preparing PDF…" : "Download summary PDF"}
            </button>
          )}
          <button className="button quiet" onClick={() => window.print()}>
            <Printer size={15} />
            Print / PDF
          </button>
          <button className="button quiet" onClick={download}>
            <Download size={15} />
            Export JSON
          </button>
        </div>
      </div>
      {pdfError && <p role="alert">{pdfError}</p>}
      <div className="report-heading">
        <span className="eyebrow">
          {sample
            ? "FICTIONAL CASE STUDY"
            : report.stored
              ? "YOUR VERIFICATION REPORT"
              : "YOUR TEXT"}
        </span>
        <h1>{report.title}</h1>
        {report.extractionNote && (
          <p className="notice submission-import-note">{report.extractionNote}</p>
        )}
        {report.originalUrl && /^https?:\/\//i.test(report.originalUrl) && (
          <p className="submission-source">
            Original article:{" "}
            <a href={report.originalUrl} target="_blank" rel="noreferrer">
              {report.originalUrl}
            </a>
          </p>
        )}
        <p>
          {report.id} <span>·</span>{" "}
          {new Date(report.date).toLocaleDateString("en", {
            day: "numeric",
            month: "long",
            year: "numeric",
          })}{" "}
          <span>·</span> {report.claims.length} passages
        </p>
      </div>
      {report.evidenceMode && <p className="notice">{report.evidenceMode}</p>}
      {report.status && (
          <div>
            <p>
      <span className={"processing-status " + report.status.toLowerCase()}>
        {report.stage === "OUT_OF_SCOPE" ? "Not assessed" : statusLabels[report.status] || report.status}
      </span>
            </p>

            {report.status === "PROCESSING" && report.stage && (
                <p role="status">
                  Current analysis stage: {report.stage.replace(/_/g, " ")}
                </p>
            )}
          </div>
      )}
      <div className="report-disclaimer">
        <Info size={17} />
        {sample ? "This is a fictional example, not a live verification."
          : report.status === "FAILED" ? "Verification failed. Any partial findings below are incomplete."
          : report.outcome === "No checkable claims" ? "No checkable claims. This submission contained no factual claims suitable for assessment within the Sri Lanka scope."
          : report.stage === "OUT_OF_SCOPE" ? "This article falls outside the Sri Lanka verification scope."
          : report.status === "COMPLETED" ? "Verification finished. Each finding applies to one claim. Open the evidence to see the passages behind it."
          : report.status === "AWAITING_VERIFICATION" ? "This older request was prepared for verification. Submit it again to run the current workflow."
          : "Verification is still in progress. No final verdict is available."}
      </div>
      {report.error && <p className="error" role="alert">{report.error}</p>}
      {(report.status === "FAILED" || report.status === "COMPLETED") && failedClaims.length > 0 && (
        <ul className="fine-print" aria-label="Reasons verification was incomplete">
          {failedClaims.map(({ item, position }) => (
            <li key={item.id}>Claim {position + 1}. {item.searchError || item.explanation}</li>
          ))}
        </ul>
      )}
      {(report.status === "COMPLETED" || report.status === "FAILED") &&
        report.claims.length > 0 && <FindingSummary claims={report.claims} />}
      {report.narrative && <NarrativePanel report={report} />}
      {report.summary && !sample && <KeyFindings summary={report.summary} />}
      {report.claims.length > 0 && <div className="report-layout">
        <aside className="claim-navigation">
          <div className="section-heading">
            <h2>{sample ? "The claims" : "Extracted claims"}</h2>
            <span>{report.claims.length}</span>
          </div>
          {report.claims.map((c, i) => (
            <button
              key={c.id}
              className={index === i ? "selected" : ""}
              onClick={() => {
                setIndex(i);
                setTab("Overview");
              }}
              aria-current={index === i ? "true" : undefined}
            >
              <span className="claim-number">{String(i + 1).padStart(2, "0")}</span>
              <p>{c.text}</p>
              <Badge finding={c.finding} />
            </button>
          ))}
          <div className="claim-nav-note">
            <ShieldCheck size={17} />
            <p>
              {sample
                ? "Each statement has its own finding. A single label can hide important differences."
                : "Your original submission is preserved. Findings and evidence will appear when verification is performed."}
            </p>
          </div>
        </aside>
        <div className="claim-workspace">
          <div className="mobile-claim-select">
            <label htmlFor="claim-select">{sample ? "Choose a claim" : "Choose a passage"}</label>
            <select
              id="claim-select"
              value={index}
              onChange={(e) => {
                setIndex(Number(e.target.value));
                setTab("Overview");
              }}
            >
              {report.claims.map((c, i) => (
                <option key={c.id} value={i}>
                  {i + 1}. {c.text}
                </option>
              ))}
            </select>
          </div>
          {claim && (
            <article className="claim-panel panel">
              <div className="claim-panel-head">
                <span className="eyebrow">
                  {sample ? "CLAIM" : "EXTRACTED CLAIM"} {String(index + 1).padStart(2, "0")} /{" "}
                  {String(report.claims.length).padStart(2, "0")}
                </span>
                <Badge finding={claim.finding} />
              </div>
              <h2>{claim.text}</h2>
              {!sample && (
                <div className="original-passage">
                  <p className="fine-print">{claim.claimType || "Unclassified"} · Original passage</p>
                  <blockquote>{claim.originalPassage || claim.text}</blockquote>
                </div>
              )}
              <div className="report-tabs" role="tablist" aria-label="Claim details">
                {["Overview", "Evidence", "Context & dates", "Sources"].map((t) => (
                  <button
                    key={t}
                    role="tab"
                    id={"report-tab-" + t.replaceAll(" ", "-")}
                    aria-controls="report-tab-content"
                    tabIndex={tab === t ? 0 : -1}
                    onKeyDown={(event) => {
                      const tabs = ["Overview", "Evidence", "Context & dates", "Sources"];
                      const direction = event.key === "ArrowRight" ? 1 : event.key === "ArrowLeft" ? -1 : 0;
                      if (!direction) return;
                      event.preventDefault();
                      const next = tabs[(tabs.indexOf(t) + direction + tabs.length) % tabs.length];
                      setTab(next);
                      document.getElementById("report-tab-" + next.replaceAll(" ", "-"))?.focus();
                    }}
                    aria-selected={tab === t}
                    onClick={() => setTab(t)}
                    className={tab === t ? "selected" : ""}
                  >
                    {t}
                    {t === "Evidence" && <span>{sample ? claim.support.length + claim.against.length : evidence.length}</span>}
                  </button>
                ))}
              </div>
              <div className="report-tab-panel" role="tabpanel" id="report-tab-content" aria-labelledby={"report-tab-" + tab.replaceAll(" ", "-")} tabIndex={0}>
                {tab === "Overview" && (
                  <>
                    <span className="eyebrow">
                      {sample ? "EXAMPLE EXPLANATION" : "VERIFICATION STATUS"}
                    </span>
                    <p className="explanation-text">{claim.explanation}</p>
                    {claim.supportBasis === "SOURCE_ONLY" && (
                      <p className="notice">This finding cites the submitted official page as its only source.</p>
                    )}
                    {!!claim.unreadableSourceHosts?.length && (
                      <p className="notice">TruthLens could not read pages from {claim.unreadableSourceHosts.join(", ")}.</p>
                    )}
                    <div className="insight-box">
                      <span className="proof-icon amber">
                        <Scale size={19} />
                      </span>
                      <div>
                        <h3>What to keep in mind</h3>
                        <p>{claim.context}</p>
                      </div>
                    </div>
                    {!sample && <ScoreDetails claim={claim} />}
                    {(sample || claim.confidenceReason || claim.confidence !== "Not assessed") && <div className="confidence-row">
                      <span>
                        <ShieldCheck size={17} />
                        Evidence confidence
                      </span>
                      <strong>{sample ? "Illustrative only" : claim.confidence}</strong>
                    </div>}
                    {!sample && claim.confidenceReason && <p className="fine-print">{claim.confidenceReason}</p>}
                    <details className="original-passage">
                      <summary>
                        Read the original submission <ChevronDown size={15} />
                      </summary>
                      <blockquote>{report.content}</blockquote>
                    </details>
                  </>
                )}
                {tab === "Evidence" && (
                  <>
                    <div className="evidence-intro">
                      <Globe size={18} />
                      <p>
                        {sample
                          ? "Fictional passages show how both sides of a claim will be presented."
                          : `Evidence search: ${claim.searchStatus || "Not started"}. ${claim.searchError || "Passages are grouped by how they relate to this claim."}`}
                      </p>
                    </div>
                    {!sample && <SearchDiagnostics claim={claim} />}
                    {evidenceGroups.filter((group) => !sample || group.style !== "context").map((group) => {
                      const items = sample ? [] : evidence.filter((source) =>
                        group.style === "context"
                          ? !["Supports claim", "Contradicts claim"].includes(source.relationship)
                          : source.relationship === group.relation,
                      );
                      const passages = items.length ? [] : group.passages;
                      return (
                        <section className={"evidence-section " + group.style} key={group.title}>
                          <h3>{group.title}<span>{items.length + passages.length}</span></h3>
                          {items.map((source) => <EvidenceCard source={source} key={source.id || source.url + (source.quote || "")} />)}
                          {passages.map((passage, i) => (
                            <div className="evidence-card" key={i}>
                              <span className="eyebrow">{sample ? "Fictional excerpt" : "Stored passage"}</span>
                              <blockquote>“{passage}”</blockquote>
                            </div>
                          ))}
                          {!items.length && !passages.length && <p className="empty-evidence">No passages in this section.</p>}
                        </section>
                      );
                    })}
                    {!sample && sources[0]?.independenceNote && <Note>{sources[0].independenceNote}</Note>}
                    <Note>
                      A missing contradicting passage does not prove a claim is supported. Evidence
                      must be relevant, current, and independent.
                    </Note>
                  </>
                )}
                {tab === "Context & dates" && (
                  <>
                    <span className="eyebrow">CONTEXT MATTERS</span>
                    <h3>Look beyond the sentence.</h3>
                    <p>{claim.context}</p>
                    <div className="metadata-grid">
                      {(() => {
                        const facts = contextFacts(claim, sample);
                        return [
                          ["Most recent source date", facts.published],
                          ["Evidence documents", sample ? "Fictional" : String(sources.length)],
                          ["Time period of evidence", facts.period],
                          ["Conflict status", sample && index === 1 ? "Scope disagreement (sample)" : facts.conflict],
                        ];
                      })().map(([t, v]) => (
                        <div key={t}>
                          <span>{t}</span>
                          <strong>{v}</strong>
                        </div>
                      ))}
                    </div>
                    <Note>
                      Old evidence is not automatically wrong. Its relevance depends on the time and
                      context of the claim.
                    </Note>
                  </>
                )}
                {tab === "Sources" && (
                  <>
                    <span className="eyebrow">SOURCE TRANSPARENCY</span>
                    <h3>Know where the information begins.</h3>
                    {sample ? (
                      <div className="source-preview">
                        <span>
                          <Globe size={24} />
                        </span>
                        <div>
                          <h3>Fictional Riverton Transport Authority</h3>
                          <p>Example only · No real source or quotation is represented.</p>
                          <small>Credibility: not assessed · Method: not applied</small>
                        </div>
                      </div>
                    ) : (
                      <div>
                        {sources.length
                          ? sources.map((source) => <EvidenceCard key={source.url} source={source} />)
                          : <p>{claim.searchError || "No sources were retrieved for this claim."}</p>}
                        {sources[0]?.independenceNote && <Note>{sources[0].independenceNote}</Note>}
                      </div>
                    )}
                    <button className="text-button" onClick={() => go("sources")}>
                      Explore the source library <ArrowUpRight size={15} />
                    </button>
                    <Note>
                      A source’s reputation is context—not proof that a particular claim is correct.
                    </Note>
                  </>
                )}
              </div>
            </article>
          )}
        </div>
      </div>}
      <div className="print-report">
        <h2>Verification report · {report.id}</h2>
        {report.evidenceMode && <p>{report.evidenceMode}</p>}
        {report.outcome && <p>{report.outcome}</p>}
        {report.error && <p>{report.error}</p>}
        {report.extractionNote && <p>{report.extractionNote}</p>}
        {report.summary?.verifiedNews && <p><strong>Verified news</strong></p>}
        {report.summary?.conclusion && <p>{report.summary.conclusion}</p>}
        {report.summary?.confidence && <p>Overall evidence confidence · {report.summary.confidence}</p>}
        {report.claims.length > 0 && <FindingSummary claims={report.claims} />}
        {report.claims.map((c) => (
          <article key={c.id}>
            <h3>{c.text}</h3>
            {c.originalPassage && <blockquote>{c.originalPassage}</blockquote>}
            <p>{c.finding}</p>
            <p>{c.explanation}</p>
            <h4>Supporting evidence</h4>
            {c.evidence?.some((item) => item.relationship === "Supports claim")
              ? c.evidence.filter((item) => item.relationship === "Supports claim")
                .map((item) => <EvidenceCard source={item} key={item.id || item.url + item.quote} />)
              : <p>{c.support.join(" ") || "None available."}</p>}
            <h4>Contradicting evidence</h4>
            {c.evidence?.some((item) => item.relationship === "Contradicts claim")
              ? c.evidence.filter((item) => item.relationship === "Contradicts claim")
                .map((item) => <EvidenceCard source={item} key={item.id || item.url + item.quote} />)
              : <p>{c.against.join(" ") || "None available."}</p>}
            <p>{c.context}</p>
            <p>Evidence confidence · {c.confidence}</p>
            {c.confidenceReason && <p>{c.confidenceReason}</p>}
          </article>
        ))}
      </div>
    </div>
  );
}
