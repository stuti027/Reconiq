# Governance service (Phase 8)

Authentication, authorization, and audit for ReconIQ. Port **8092**.

## Login server addresses

| Variable | Meaning |
|---|---|
| `OIDC_ISSUER_URI` | The realm's address as the browser uses it. Every access token and ID token must name exactly this issuer; others are refused. |
| `OIDC_INTERNAL_URI` | Optional. The same realm as this service reaches it, used only to fetch signing keys and exchange login codes. Defaults to `OIDC_ISSUER_URI`. |

## Docker

`docker-compose.phase8.yml` builds and runs this service with the team stack; its header lists the command and the settings. The audit signing key stays outside the image and is mounted read-only as a Compose secret.

## Submitting audit events

`POST /api/audit/system-events` with `{"action", "source", "details"}`.

REVIEWER only, because the events record review actions. Other roles, including ADMIN and VIEWER, receive **403**. Unauthenticated callers receive **401**.

The actor and roles are taken from the verified token (`preferred_username`, or the token subject when it is absent). An `actor` or role in the request body is ignored.

`action`, `source`, and `details` still come from the caller. A reviewer who calls this endpoint directly can therefore record an action that did not happen, but only under their own name.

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
      "actorRoles": null,
      "action": "AUTO_RESOLVE",
      "source": "reporting-service",
      "details": "caseId=int-001"
    },
    {
      "id": 11,
      "occurredAt": "2026-09-04T11:00:00Z",
      "eventType": "USER",
      "actor": "asha",
      "actorRoles": null,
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
| `actor` | string | yes | yes | Username of the signed-in user. `null` for events without a user. |
| `actorRoles` | string | yes | yes | Roles in that user's token, comma separated. `null` when not recorded. |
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

The endpoint recomputes each record hash and verifies its signature, then checks that the records still form the chain they were written in. Records are checked in ascending `id` order. Verification does not change stored records.

### Hash chain

Each record stores a `sequenceNumber` (from 1, without gaps) and the `previousHash` of the record before it. Both are part of its signed hash. The table `audit_chain_head` holds one signed row with the newest sequence number and hash, so deleting the newest records is detected as well.

Records written before the chain existed keep their original hash. The first chained record links to a hash over all of them, so from then on deleting one of those is detected too.

If the chain head is deleted or altered, new events are refused instead of starting a new chain, because that would hide the damage. Review actions still succeed; reporting-service logs that the audit write failed.

Somebody who can write to the database can restore an older copy of both tables, or empty both, and what remains is consistent in itself. Nothing stored in the same database can show that. The checkpoint does.

### Checkpoint

After every event the service writes the newest sequence number and hash, signed with the audit key, to `audit-checkpoint.json` in the folder `AUDIT_CHECKPOINT_DIR`. The verification passes only when the database still holds the record the checkpoint names. New events are refused under the same condition, so a rollback cannot be covered up by writing more events.

Create the checkpoint once, on a new installation or when upgrading. The trail must pass every other check first:

```text
java -jar governance-service.jar --audit.checkpoint.initialize=true
```

The service then stops. Start it normally afterwards. It never creates a missing checkpoint by itself, so deleting the checkpoint and the database together is detected as well. An existing checkpoint is never replaced. What was deleted before the first checkpoint cannot be found out.

| Situation | Verification | New events |
|---|---|---|
| Folder not set | fails, `CHECKPOINT_NOT_CONFIGURED` | accepted |
| Checkpoint deleted | fails, `CHECKPOINT_MISSING` | refused |
| Checkpoint edited, or signed with another key | fails, `CHECKPOINT_INVALID` | refused |
| Checkpoint cannot be opened | fails, `CHECKPOINT_UNAVAILABLE` | refused |
| Database emptied or an older copy restored | fails, `HISTORY_ROLLED_BACK` | refused |
| Service stopped between storing an event and writing the checkpoint | passes | accepted, the checkpoint catches up |

**Where to keep it.** The checkpoint helps only if whoever can change the database cannot also change it:

- Put the folder on other storage than the database, with other access rights, and leave it out of the database's backups. The default in Docker is a separate volume on the same machine, which is enough for development only.
- Keep the signing key away from the database too. Whoever has the key can sign anything.
- **Limit:** restoring an old database *and* the old checkpoint from the same moment is not detected, because both are genuine. An ordinary folder cannot prevent that. For protection against somebody who controls the whole machine, also send the checkpoints to storage that only allows adding, such as a log server or object storage with a retention lock. The service logs each one as `Audit checkpoint <sequence> <hash>`. The verification response has `checkpointSequence`, which must never be lower than one noted before.
- Run one instance of the service per checkpoint folder.

**After restoring a backup on purpose,** the verification fails as intended. Keep the old checkpoint file as evidence of how far the trail had reached, move it out of the folder, and create a new checkpoint. That is recorded in the trail as `CHECKPOINT_CREATED`.

Successful verification:

```json
{
  "checked": 25,
  "passed": true,
  "firstFailedId": null,
  "problem": null,
  "chainLength": 25,
  "chainHead": "9f2c...",
  "checkpointSequence": 25
}
```

Failed verification:

```json
{
  "checked": 25,
  "passed": false,
  "firstFailedId": 12,
  "problem": "RECORDS_MISSING",
  "chainLength": 26,
  "chainHead": "9f2c...",
  "checkpointSequence": 26
}
```

| Field | Type | Meaning |
|---|---|---|
| `checked` | integer | Number of records examined. |
| `passed` | boolean | `true` only when every record's hash, signature, and place in the chain are valid, the chain head matches, and the database holds the record the checkpoint names. |
| `firstFailedId` | integer or null | Id of the first failing record in ascending id order. `null` when all pass, or when the fault is not at one record. |
| `problem` | string or null | `RECORD_ALTERED`, `RECORDS_MISSING` (before `firstFailedId`, or the newest ones when it is `null`), `ORDER_CHANGED`, `LINK_BROKEN`, `CHAIN_HEAD_INVALID`, or one of the problems listed under "Checkpoint". |
| `chainLength` | integer or null | Number of chained records according to the signed head. `null` before the first one. |
| `chainHead` | string or null | Hash of the newest record. |
| `checkpointSequence` | integer or null | Sequence number in the checkpoint. `null` when there is no genuine checkpoint. |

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
