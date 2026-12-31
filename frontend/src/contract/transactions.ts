// Response types for Page 2 (contract 2.6-2.8) and the calls that fetch them.

import { apiFetch } from "../lib/api";
import type { KeyCount, Maybe, Money, PageResult } from "./types";

export interface TransactionRow {
  eventId: string;
  transactionId: string;
  source: string;
  eventTimestamp: string;
  transactionType: string | null;
  amount: Money | null;
  status: string | null;
  canonicalStatus: string;
  merchantId: string | null;
  settlementId: string | null;
  /** Phase 3's latest result, null while it has none for this event. */
  matchStatus: string | null;
}

export interface CanonicalRow extends Omit<TransactionRow, "matchStatus"> {
  referenceId: string | null;
  referenceKey: string | null;
  customerId: string | null;
  description: string | null;
  processedAt: string;
}

export interface RawEvent {
  eventType: string | null;
  ingestedAt: string | null;
  rawPayload: unknown;
}

export interface MatchResult {
  status: string;
  strategy: string;
  gatewayEventId: string | null;
  bankEventId: string | null;
  matchedAt: string;
}

/** Contract 2.9. Each transaction counts once, by its latest result. */
export interface MatchSummary {
  transactions: number;
  withResult: number;
  matchRate: Maybe<number>;
  byStatus: KeyCount[];
  byStrategy: KeyCount[];
}

export interface TransactionDetail {
  canonical: CanonicalRow;
  raw: Maybe<RawEvent>;
  matchResults: Maybe<MatchResult[]>;
}

export interface CurrencyTotal {
  currency: string;
  count: number;
  total: Money;
}

export interface TransactionStats {
  bySource: KeyCount[];
  byCanonicalStatus: KeyCount[];
  amountByCurrency: CurrencyTotal[];
  withoutAmount: number;
  topMerchants: KeyCount[];
  normalizationLatency: Maybe<{ medianSeconds: number; maxSeconds: number }>;
}

/** Contract 2.7 filters. Empty strings mean "all". */
export interface TransactionFilters {
  source: string;
  merchant: string;
  status: string;
  currency: string;
  from: string; // UTC instant
  to: string; // UTC instant, exclusive
  q: string;
  match: string; // Phase 3's latest result
}

export const NO_FILTERS: TransactionFilters = { source: "", merchant: "", status: "", currency: "", from: "", to: "", q: "", match: "" };

function query(filters: TransactionFilters, extra: Record<string, string> = {}): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries({ ...filters, ...extra })) {
    if (value !== "") params.set(key, value);
  }
  const text = params.toString();
  return text ? `?${text}` : "";
}

export const fetchTransactionStats = (filters: TransactionFilters) =>
  apiFetch<TransactionStats>(`/api/reporting/transactions/stats${query(filters)}`);

export const fetchTransactions = (filters: TransactionFilters, page: number, size: number, sort: string) =>
  apiFetch<PageResult<TransactionRow>>(
    `/api/reporting/transactions${query(filters, { page: String(page), size: String(size), sort })}`,
  );

export const fetchMatchSummary = () => apiFetch<Maybe<MatchSummary>>("/api/reporting/reconciliation/summary");

export const fetchTransactionDetail = (eventId: string) =>
  apiFetch<TransactionDetail>(`/api/reporting/transactions/${encodeURIComponent(eventId)}`);
