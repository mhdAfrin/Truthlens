import { ArrowUpRight, ShieldCheck } from "lucide-react";

import { stages } from "./sampleData";

import { Note } from "./UI";
export function MethodPage() {
  return (
    <div className="page-container">
      <div className="method-hero">
        <span className="eyebrow">THE TRUTHLENS APPROACH</span>
        <h1>
          Show the reasoning.
          <br />
          <em>Keep the human judgment.</em>
        </h1>
        <p>
          TruthLens follows Sri Lanka-related claims from the original article to official
          documents. Each report shows the passages used to assess its claims.
        </p>
      </div>
      <div className="method-steps">
        {stages.map((s, i) => (
          <div key={s}>
            <span>{String(i + 1).padStart(2, "0")}</span>
            <div>
              <h2>{s}</h2>
              <p>
                {
                  [
                    "Preserve the words, link and surrounding context.",
                    "Separate factual statements from opinions and predictions.",
                    "Search for evidence across the six approved Sri Lankan domains.",
                    "Read the original documents and compare the subject, event and context.",
                    "Make dates, disagreements and missing information visible.",
                    "Explain the finding and link to supporting or contradicting passages.",
                  ][i]
                }
              </p>
            </div>
            <ArrowUpRight size={18} />
          </div>
        ))}
      </div>
      <div className="principles-grid">
        {[
          [
            "No evidence ≠ false",
            "An incomplete search and an evidence-based contradiction are different things.",
          ],
          [
            "History is a signal",
            "Previous findings must be reassessed; current claim-specific evidence comes first.",
          ],
          [
            "Uncertainty stays visible",
            "Mixed or insufficient evidence should remain visible in the report.",
          ],
        ].map(([t, p]) => (
          <section className="panel" key={t}>
            <ShieldCheck size={23} />
            <h3>{t}</h3>
            <p>{p}</p>
          </section>
        ))}
      </div>
      <Note>
        This prototype uses GPT-OSS 20B for extraction and assessment. The report shows which
        passages supported the finding and where evidence was insufficient.
      </Note>
    </div>
  );
}
