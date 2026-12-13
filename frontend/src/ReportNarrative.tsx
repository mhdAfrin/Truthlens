import type { Claim, VerificationReport } from "./types";
import "./styles/report-narrative.css";

function Citations({ ids, report }: { ids: string[]; report: VerificationReport }) {
  const sources = report.claims.flatMap(claim => claim.evidence ?? []);
  return <div className="tl-citations">
    {Array.from(new Set(ids)).map(id => {
      const source = sources.find(item => item.id === id);
      if (!source) return null;
      const title = "[" + id + "] " + (source.title || source.publisher);
      return /^https?:\/\//i.test(source.url)
        ? <a key={id} href={source.url} target="_blank" rel="noreferrer">{title}</a>
        : <span key={id}>{title}</span>;
    })}
  </div>;
}

export function NarrativePanel({ report }: { report: VerificationReport }) {
  const narrative = report.narrative;
  if (!narrative) return null;
  return (
    <section className="tl-narrative" aria-label="Verification summary">
      <div className="tl-summary-heading">
        <h2>Verification summary</h2>
        <span>{narrative.method === "GEMINI" ? "AI-written summary" : "Summary from saved findings"}</span>
      </div>
      <strong>Article verdict · {report.summary?.verdict ?? "Not assessed"}</strong>
      <p>{narrative.verificationSummary}</p>
      <Citations ids={narrative.summaryEvidenceIds} report={report} />
      {narrative.keyDiscrepancy && (
        <div className="tl-discrepancy">
          <strong>Key discrepancy</strong>
          <p>{narrative.keyDiscrepancy}</p>
          <Citations ids={narrative.discrepancyEvidenceIds} report={report} />
        </div>
      )}
      {narrative.limitations.length > 0 && (
        <details><summary>Limitations</summary>
          <ul>{narrative.limitations.map(note => <li key={note}>{note}</li>)}</ul>
        </details>
      )}
    </section>
  );
}

export function ScoreDetails({ claim }: { claim: Claim }) {
  const evidence = claim.evidence ?? [];
  const pages = claim.retrieval?.pages ?? [];
  const factors = claim.scoreBreakdown ?? [];
  const hasScore = typeof claim.evidenceScore === "number" && factors.length === 5 && !claim.scoreIssue;
  return (
    <details className="tl-score">
      <summary>View evidence and score{hasScore && " · " + claim.evidenceScore + "/100"}</summary>
      {hasScore ? <>
        <p><strong>Evidence strength</strong> for this claim</p>
        {factors.map(part => (
          <div className="tl-factor" key={part.factor}>
            <div><strong>{part.factor}</strong> {part.points}/{part.maximum}</div>
            <progress value={part.points} max={part.maximum} aria-label={part.factor} />
            {part.reason && <small>{part.reason}</small>}
          </div>
        ))}
        <p>{factors.map(part => part.points).join(" + ")} = {claim.evidenceScore}/100</p>
      </> : <p>{claim.scoreIssue || "No numerical evidence score was supplied."}</p>}
      <strong>Evidence for this claim</strong>
      {evidence.length === 0 && <p>No passages are available.</p>}
      {evidence.map(source => (
        <div key={source.id || source.url + source.quote} className="tl-source">
          <strong>[{source.id}] {source.relationship}</strong>
          <div>{source.publisher} · {source.publicationDate || "Date unavailable"}</div>
          {/^https?:\/\//i.test(source.url) ?
            <a href={source.url} target="_blank" rel="noreferrer">{source.title || source.url}</a>
            : <span>{source.title || "Link unavailable"}</span>}
          {source.pdfPage && <span> · Page {source.pdfPage}</span>}
          {source.section && <div>{source.section}</div>}
          {source.quote && <blockquote>{source.quote}</blockquote>}
          {source.assessmentReason && <p>{source.assessmentReason}</p>}
        </div>
      ))}
      {!!pages.length && <><strong>Pages checked</strong>
        <ul>{pages.map((page, i) => <li key={i}>{page.url} · {page.status}
          {page.fallback && " (search excerpt used)"}</li>)}</ul>
      </>}
      {claim.limitations?.map(note => <p key={note}>{note}</p>)}
    </details>
  );
}
