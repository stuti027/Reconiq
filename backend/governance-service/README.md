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
