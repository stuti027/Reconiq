export interface CountGroup {
  key: string;
  count: number;
}

export interface EndToEndStats {
  medianSeconds: number;
  maxSeconds: number;
}

export interface Unavailable {
  available: false;
  reason: string;
}

export type AvailableValue<T> = T | Unavailable;

export interface InvestigationStats {
  byStage: CountGroup[];
  byResult: CountGroup[];
  failuresByReason: CountGroup[];
  endToEnd: AvailableValue<EndToEndStats>;
  pastCasesStored: number;
}

export interface InvestigationListItem {
  caseId: string;
  sourcePhase: string;
  status: string;
  resultStatus: string | null;
  attempts: number | null;
  receivedAt: string | null;
  finishedAt: string | null;
  deliveredAt: string | null;
}

export interface InvestigationPage {
  items: InvestigationListItem[];
  page: number;
  size: number;
  total: number;
}

export interface EvidenceView {
  kind: string;
  refId: string;
}

export interface StoredResult {
  status: string;
  rootCause: string | null;
  citedEvidence: EvidenceView[];
  examinedEvidence: EvidenceView[];
  failureReason: string | null;
  attempts: number;
  model: string | null;
  investigatedAt: string | null;
}

export interface InvestigationDetail {
  caseId: string;
  sourcePhase: string;
  transactionIds: string[];
  status: string;
  result: StoredResult | null;
  receivedAt: string | null;
  finishedAt: string | null;
  deliveredAt: string | null;
  deliveryAttempts: number;
  lastError: string | null;
}

export interface AnomaliesSummary {
  casesFromAnomalies: number;
  anomalies: AvailableValue<unknown>;
}

const LABELS: Record<string, string> = {
  RECEIVED: "Received",
  IN_PROGRESS: "In progress",
  AWAITING_DELIVERY: "Awaiting delivery",
  DELIVERED: "Delivered",
  FAILED: "Failed",
  RESOLVED: "Resolved",
  LOW_CONFIDENCE: "Low confidence",
  PHASE_3: "Phase 3",
  PHASE_6: "Phase 6",
  transaction: "Transaction",
  past_case: "Past case",
  PHASE6_NOT_BUILT: "Phase 6 is not built",
  NO_DATA_YET: "No finished cases yet",
};

export function formatLabel(value: string | null | undefined): string {
  if (!value) return "\u2014";
  return LABELS[value] ?? value;
}

export function statusTone(
  value: string | null | undefined
): "success" | "warning" | "danger" | "info" {
  switch (value) {
    case "DELIVERED":
    case "RESOLVED":
      return "success";
    case "IN_PROGRESS":
    case "AWAITING_DELIVERY":
    case "LOW_CONFIDENCE":
      return "warning";
    case "FAILED":
      return "danger";
    default:
      return "info";
  }
}

export function countFor(groups: CountGroup[], key: string): number {
  return groups.find((group) => group.key === key)?.count ?? 0;
}

export function sumCounts(groups: CountGroup[]): number {
  return groups.reduce((total, group) => total + group.count, 0);
}

export function isUnavailable(
  value: AvailableValue<unknown> | null | undefined
): value is Unavailable {
  return (
    typeof value === "object" &&
    value !== null &&
    "available" in value &&
    value.available === false
  );
}

export function unavailableMessage(reason: string): string {
  switch (reason) {
    case "PHASE6_NOT_BUILT":
      return "Phase 6 has not been built. Anomaly records are not available, so this page does not show anomaly charts or counts. The number above is only investigation cases whose source phase is Phase 6.";
    case "NO_DATA_YET":
      return "No investigation has a finished time yet, so median and maximum duration are not available.";
    default:
      return `Unavailable: ${formatLabel(reason)}.`;
  }
}
