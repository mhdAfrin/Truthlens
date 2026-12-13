// TruthLens Shared Type Definitions

// Account Types
export type Account = {
  id: string;
  name: string;
  email: string;
  role: "USER" | "ADMIN";
  active: boolean;
};

// API Types
export type CsrfToken = {
  token: string;
  headerName: string;
};

// Verification & Report Types
export type Finding =
  | "Supported"
  | "Contradicted"
  | "Mixed evidence"
  | "Mixed"
  | "Insufficient evidence"
  | "Not assessed";

export type EvidenceSource = {
  id?: string;
  pdfPage?: number;
  assessmentReason?: string;
  title: string;
  url: string;
  snippet?: string;
  sourceType: string;
  relationship: string;
  publisher: string;
  publicationDate: string;
  quote?: string;
  sourceTypeReason?: string;
  independenceNote?: string;
  section?: string;
  matches?: { subject: string; event: string; date: string; number: string };
};

export type Claim = {
    evidenceScore?: number;

  scoreBreakdown?: {
    factor: string;
    points: number;
    maximum: number;
    reason?: string;
  }[];

  limitations?: string[];
  scoreIssue?: string;
  id: number;
  claimType?: string;
  originalPassage?: string;
  startOffset?: number;
  endOffset?: number;
  searchStatus?: string;
  searchError?: string;
  unreadableSourceHosts?: string[];
  supportBasis?: "INDEPENDENT" | "SOURCE_ONLY";
  retrieval?: {
    queries?: string[];
    widerSearch?: boolean;
    documentsOpened?: number;
    passagesConsidered?: number;
    passagesSent?: number;
    pages?: { url: string; status: string; fallback?: string; submitted?: boolean }[];
  };
  assessmentFailed?: boolean;
  evidence?: EvidenceSource[];
  supportingEvidenceIds?: string[];
  contradictingEvidenceIds?: string[];
  text: string;
  finding: Finding;
  explanation: string;
  support: string[];
  against: string[];
  context: string;
  confidence: string;
  confidenceReason?: string;
};

export type SummaryItem = { claimId: number; claim: string; reason: string; gap?: string };

export type ReportSummary = {
  headline: string;
  confidence?: "High" | "Moderate" | "Low" | "Not assessed";
  conclusion?: string;
  verifiedNews?: boolean;
  established: SummaryItem[];
  statedBySourceOnly: SummaryItem[];
  contradicted: SummaryItem[];
  mixed: SummaryItem[];
  open: SummaryItem[];
  notChecked: number;
  outOfDomain?: SummaryItem[];
  verdict?: string;
  evidenceCoveragePercent?: number;
};

export type VerificationReport = {
  narrative?: ReportNarrative;
  verifiedAt?: string;
  summary?: ReportSummary;
  id: string;
  title: string;
  content: string;
  date: string;
  sample: boolean;
  claims: Claim[];
  extractionNote?: string;
  error?: string;
  evidenceMethod?: string;
  evidenceMode?: string;
  outcome?: "No checkable claims" | "Verification failed";
  inputType?: string;
  originalUrl?: string;
  resolvedUrl?: string;
  stored?: boolean;
  status?: string;
  stage?: string;
  reportAvailable?: boolean;
  accountOwned?: boolean;
  textMetrics?: {
    characters: number;
    words: number;
    paragraphs: number;
  };
};

export type ReportNarrative = {
  method: "GEMINI" | "TEMPLATE";

  verificationSummary: string;

  summaryEvidenceIds: string[];

  keyDiscrepancy: string | null;

  discrepancyEvidenceIds: string[];

  limitations: string[];
};