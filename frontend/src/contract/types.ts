// Types for the reporting API, following docs/phase7-api-contract.md (section 1).

/** Contract 1.3: a value that can't be computed yet. Never shown as 0. */
export interface Unavailable {
  available: false;
  reason: string;
}

/** A field typed `T | Unavailable` in the contract. */
export type Maybe<T> = T | Unavailable;

export function isUnavailable(value: unknown): value is Unavailable {
  return (
    typeof value === "object" &&
    value !== null &&
    (value as { available?: unknown }).available === false
  );
}

/** Contract 1.1: value is a string with 2 decimals. Never add different currencies. */
export interface Money {
  value: string;
  currency: string;
}

/** Contract 1.4: one grouped count. */
export interface KeyCount {
  key: string;
  count: number;
}

/** Contract 1.5. */
export interface PageResult<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
}
