# Governance service (Phase 8)

Authentication, authorization, and audit for ReconIQ. Port **8092**.

## Audit read API (Phase 8.5)

`GET /api/admin/audit`

ADMIN only. REVIEWER and other authenticated roles receive **403**. Unauthenticated callers receive **401**.

### Query parameters

| Parameter | Required | Format | Meaning |
|---|---|---|---|
| `from` | no | ISO-8601 UTC instant (`2026-09-06T10:00:00Z`), offset date-time, or calendar date (`2026-09-06`) | Inclusive start of `occurredAt`. A date-only value starts at `00:00:00Z` that day. |
| `to` | no | Same formats as `from` | Exclusive end of `occurredAt` for an instant. A date-only value includes the whole UTC day. |
| `eventType` | no | string | Exact match on `eventType` (`USER` or `SYSTEM`). |
| `actor` | no | string | Exact match on `actor`. |
| `source` | no | string | Exact match on `source`. |
| `page` | no | integer, `>= 0` | Zero-based page number. Default **0**. |
| `size` | no | integer, `1` to `100` | Page size. Default **25**. |

Invalid dates, `from` after `to`, `page < 0`, `size < 1`, `size > 100`, or a non-integer `page`/`size` return **400** `{"error":"..."}`.

### Sort order

Newest first: `occurredAt` descending, then `id` descending.

Filtering and pagination run in the database. The service does not load the full audit table into memory.

### Response JSON

```json
{
  "items": [
    {
      "id": 12,
      "occurredAt": "2026-09-05T12:00:00Z",
      "eventType": "SYSTEM",
      "actor": null,
      "action": "AUTO_RESOLVE",
      "source": "reporting-service",
      "details": "caseId=int-001"
    },
    {
      "id": 11,
      "occurredAt": "2026-09-04T11:00:00Z",
      "eventType": "USER",
      "actor": "asha",
      "action": "REJECT",
      "source": null,
      "details": "case-2"
    }
  ],
  "page": 0,
  "size": 25,
  "total": 2,
  "totalRecords": 2,
  "totalPages": 1
}
```

#### Page fields

| Field | Type | Required | Meaning |
|---|---|---|---|
| `items` | array of audit records | yes | Current page, newest first. Empty array when nothing matches. |
| `page` | integer | yes | Current zero-based page. |
| `size` | integer | yes | Page size used for this response. |
| `total` | integer | yes | Total matching records. Same value as `totalRecords`. |
| `totalRecords` | integer | yes | Total matching records. |
| `totalPages` | integer | yes | Number of pages. `0` when `totalRecords` is `0`. |

#### Item fields

| Field | Type | Required | Nullable | Meaning |
|---|---|---|---|---|
| `id` | integer | yes | no | Audit record id. |
| `occurredAt` | string | yes | no | ISO-8601 UTC instant with `Z`. |
| `eventType` | string | yes | no | `USER` or `SYSTEM`. |
| `actor` | string | yes | yes | Username for user actions. `null` for system events. |
| `action` | string | yes | no | Action name, for example `APPROVE`, `REJECT`, `LOGIN`, `MATCH_FAILED`. |
| `source` | string | yes | yes | Origin of a system event. `null` for user actions. |
| `details` | string | yes | yes | Optional event details. |

`recordHash` and `recordSignature` are stored for integrity checks and are not included in this list response.

An empty match returns:

```json
{
  "items": [],
  "page": 0,
  "size": 25,
  "total": 0,
  "totalRecords": 0,
  "totalPages": 0
}
```

## Audit verification API (Phase 8.6)

`POST /api/admin/audit/verify`

ADMIN only. REVIEWER and other authenticated roles receive **403**. Unauthenticated callers receive **401**.

The endpoint recomputes each record hash with `AuditRecordHasher` and verifies the stored signature with `AuditRecordSigner`. Records are checked in ascending `id` order. Verification does not change stored records.

Successful verification:

```json
{
  "checked": 25,
  "passed": true,
  "firstFailedId": null
}
```

Failed verification:

```json
{
  "checked": 25,
  "passed": false,
  "firstFailedId": 12
}
```

| Field | Type | Meaning |
|---|---|---|
| `checked` | integer | Number of records examined. |
| `passed` | boolean | `true` only when every checked record passes both hash and signature verification. |
| `firstFailedId` | integer or null | Id of the first failing record in ascending id order, or `null` when all pass. |

## Audit signing key

Audit signatures use a persistent RSA key. The service does not generate a new signing key at startup.

Configure one of:

| Variable | Meaning |
|---|---|
| `AUDIT_SIGNING_PRIVATE_KEY_PATH` | Path to an unencrypted PKCS#8 PEM private key. PKCS#1 PEM is also accepted. |
| `AUDIT_SIGNING_PRIVATE_KEY` | Inline private key PEM. Used when the path is empty. |
| `AUDIT_SIGNING_PUBLIC_KEY_PATH` | Optional path to the matching X.509 public key. |
| `AUDIT_SIGNING_PUBLIC_KEY` | Optional inline public key PEM. |

When the public key is omitted, it is derived from the RSA private key. A path takes precedence over the matching inline value.

Generate a key locally and keep the private key out of Git:

```text
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out audit-signing-private.pem
openssl pkey -in audit-signing-private.pem -pubout -out audit-signing-public.pem
```

Startup fails with a clear error when the key is missing or invalid. Keep the same key across restarts so previously signed records remain verifiable.

Records signed with the earlier in-memory key cannot be verified after that process ended, because that key was never stored. Those records are left unchanged. Re-signing them would replace the original signature and is not done automatically.

New records store `occurredAt` truncated to microseconds before hashing, which matches the timestamp precision kept by the database. Hashing still uses `Instant.toString()`, so existing records whose timestamp text is unchanged by persistence continue to verify. Records that were hashed from nanosecond timestamps and later reloaded cannot be recovered, because the original nanosecond value is not stored. Those hashes are not rewritten.
