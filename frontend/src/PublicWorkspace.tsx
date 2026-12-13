import { useEffect, useState } from "react";
import { Shell } from "./Shell";
import { currentPage, go } from "./navigation";
import { sampleReport } from "./sampleData";
import { type VerificationReport } from "./types";
import { api } from "./api";

// Feature modules
import { useAuth } from "./AuthContext";
import { WelcomePage } from "./WelcomePage";
import { LoginPage } from "./LoginPage";
import { AccountPage } from "./AccountPage";
import { Protected } from "./Protected";
import { Registration } from "./Registration";
import { StoredReportPage } from "./StoredReportPage";
import { openStoredReport } from "./historyApi";
import { LibraryPage } from "./LibraryPage";

// Pages
import { VerifyPage } from "./VerifyPage";
import { ReportPage } from "./ReportPage";
import { ClaimsPage } from "./ClaimsPage";
import { SourcesPage } from "./SourcesPage";
import { MethodPage } from "./MethodPage";
import { HelpPage } from "./HelpPage";

export function PublicWorkspace() {
  const { user, loading, refresh } = useAuth();
  const [page, setPage] = useState(currentPage);
  const [report, setReport] = useState<VerificationReport>(sampleReport);
  const [reports, setReports] = useState<VerificationReport[]>([sampleReport]);
  const [saved, setSaved] = useState<string[]>([]);
  const [reportId, setReportId] = useState(() => location.hash.split("/")[1] || "");

  useEffect(() => {
    const onHash = () => {
      setPage(currentPage());
      setReportId(location.hash.split("/")[1] || "");
      window.scrollTo({ top: 0, behavior: "instant" });
    };
    window.addEventListener("hashchange", onHash);
    return () => window.removeEventListener("hashchange", onHash);
  }, []);

  useEffect(() => {
    const latest = sessionStorage.getItem("truthlens-latest-verification");
    if (!latest) return;
    api<VerificationReport>("/api/verifications/" + encodeURIComponent(latest))
      .then((item) => setReports([item, sampleReport]))
      .catch(() => {});
  }, [page]);

  useEffect(() => {
    if (!loading && user && (page === "welcome" || page === "login")) {
      go("verify");
    }
  }, [loading, user, page]);

  useEffect(() => {
    setReports([sampleReport]);
    setReport(sampleReport);
    setSaved([]);
  }, [user?.id]);

  function openReport(r: VerificationReport) {
    if (r.stored) {
      openStoredReport(r.id);
      return;
    }
    setReport(r);
    go("report");
  }

  if (page === "admin") {
    location.replace("/admin");
    return null;
  }

  if (page === "welcome") {
    return <WelcomePage />;
  }

  return (
    <Shell page={page}>
      {page === "verify" && (
        <Protected>
          <VerifyPage openReport={openReport} />
        </Protected>
      )}
      {page === "library" && (
        <Protected>
          <LibraryPage />
        </Protected>
      )}
      {page === "report" && reportId && <StoredReportPage id={reportId} />}
      {page === "report" && !reportId && (
        <ReportPage
          report={report}
          saved={saved.includes(report.id)}
          toggleSaved={async () => {
            if (!user) {
              go("login");
              return;
            }
            try {
              await api("/api/account/profile");
              setSaved((old) =>
                old.includes(report.id)
                  ? old.filter((id) => id !== report.id)
                  : [...old, report.id],
              );
            } catch {
              await refresh();
              go("account");
            }
          }}
        />
      )}
      {page === "claims" && <ClaimsPage reports={reports} openReport={openReport} />}
      {page === "sources" && <SourcesPage reports={reports} />}
      {page === "method" && <MethodPage />}
      {page === "help" && <HelpPage />}
      {page === "login" && <LoginPage />}
      {page === "account" && (
        <Protected>
          <AccountPage />
        </Protected>
      )}
      {page === "register" && <Registration />}
    </Shell>
  );
}
