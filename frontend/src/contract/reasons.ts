// Plain-language text for the "not available" reasons of contract 1.3 and the health reasons of 2.4.

const REASON_TEXT: Record<string, string> = {
  PHASE3_RESULTS_NOT_STORED: "Phase 3 doesn't store its match results yet",
  PHASE5_NOT_PERSISTED: "Phase 5 doesn't store its cases yet",
  PHASE5_LIST_MISSING: "Phase 5 has no case list yet",
  PHASE6_NOT_BUILT: "Phase 6 isn't built yet",
  NO_DATA_YET: "No data yet",
  SERVICE_DOWN: "The service didn't answer",
  RAW_EVENT_NOT_FOUND: "Phase 1 has no raw event for this id",
  SOURCE_NOT_READY: "The source table hasn't been created yet",
  NO_HEALTH_ENDPOINT: "No health endpoint",
  TIMEOUT: "No answer within 2 s",
  CONNECTION_REFUSED: "Not running (connection refused)",
  UNREACHABLE: "Unreachable",
  BAD_RESPONSE: "Unreadable answer",
};

export function reasonText(reason: string | null | undefined): string {
  if (!reason) return "";
  return REASON_TEXT[reason] ?? reason;
}
