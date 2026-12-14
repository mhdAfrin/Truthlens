import { useState } from "react";
import { Search } from "lucide-react";
import type { VerificationReport } from "./types";
import { Empty, Note, SectionTitle } from "./UI";

export function SourcesPage({ reports = [] }: { reports?: VerificationReport[] }) {
  const [query, setQuery] = useState("");
  const all = reports.flatMap(report => report.claims.flatMap(claim => claim.evidence || []));
  const sources = all.filter((source, index) => all.findIndex(item => item.url === source.url) === index);
  const visible = sources.filter(source =>
    [source.title, source.publisher, source.url].join(" ").toLowerCase().includes(query.toLowerCase()));
  return <div className="page-container">
    <SectionTitle tag="YOUR EVIDENCE LIBRARY" title="Source records"
      description="Original documents cited in your recent verification reports." />
    <div className="library-toolbar">
      <div className="search-field"><Search size={18} />
        <input type="search" aria-label="Search source library" placeholder="Search a title or publisher"
          value={query} onChange={event => setQuery(event.target.value)} />
      </div>
      <span className="fine-print">{visible.length} of {sources.length} sources</span>
    </div>
    <div className="sources-list">{visible.map(source => <section className="source-record panel" key={source.url}>
      <span className="eyebrow">{source.sourceType || "Source document"}</span>
      <h2>{/^https?:\/\//i.test(source.url)
        ? <a href={source.url} target="_blank" rel="noreferrer">{source.title || source.url} ↗</a>
        : source.title}</h2>
      <p className="source-metadata">{source.publisher || "Publisher unavailable"} · Published {source.publicationDate || "date unavailable"}</p>
      <details><summary>View saved excerpt</summary>
        <blockquote>{source.quote || source.snippet || "No excerpt was saved."}</blockquote>
        {source.sourceTypeReason && <p>{source.sourceTypeReason}</p>}
      </details>
    </section>)}</div>
    {!visible.length && <Empty title={query ? "No matching sources" : "Your sources will appear here"}
      description={query ? "Try another title or publisher." : "Complete a verification to build your evidence library."} />}
    <Note>This view includes sources from up to 50 recent submissions. Open the original report for every claim and its source context.</Note>
  </div>;
}
