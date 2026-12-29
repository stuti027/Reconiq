# Part 7.9: live integration run (Keycloak sign-in, Phase 5 review, Phase 8 audit)

Run on 21 Dec 2026 on branch `p7a/7.9-main-merge` (phase_7 with `main` merged in). Covers the joint test from
the Person B handoff (7.9) and the dashboard sign-in it depends on (7.10).

## What ran

| Piece | How | Port |
|---|---|---|
| Keycloak 26.8.2, realm `reconiq` | `docker compose -f docker-compose.yml -f docker-compose.keycloak.yml up -d keycloak`, then `docker/keycloak/set-demo-passwords.sh` | 8180 |
| Database | pgvector Postgres 16 with the Phase 2 and Phase 4 sample rows | 55432 |
| resolution-service (Phase 5) | jar from `main`, unchanged, `-Duser.timezone=UTC` | 8085 |
| governance-service (Phase 8) | jar, RSA audit signing key kept outside git, `OIDC_ISSUER_URI` = the realm | 8092 |
| reporting-service (Phase 7) | jar, `AUTH_MODE=keycloak`, `REPORTING_AUDIT_ENABLED=true` | 8095 |
| Dashboard | Vite dev server, `VITE_AUTH_MODE=keycloak`, `VITE_REVIEW_SOURCE=api`, `VITE_AUDIT_SOURCE=api` | 5173 |

Test cases were created through Phase 5's own API, the way Phase 4 would deliver them:
`POST /api/v1/cases` then `POST /api/v1/workflows/rca-callback`.

- `seed-fee-001`: a 75.00 fee, which is over Phase 5's 10.00 limit, so it went to `PENDING_REVIEW`.
- `seed-split-001`: a 0.00 split settlement, which auto-resolved to `CLOSED`.

## Results

| Check | Result |
|---|---|
| Sign-in uses Authorization Code + PKCE | Pass: the Keycloak URL carries `code_challenge_method=S256` |
| Not signed in, open `/overview` | Pass: sent to `/login` |
| After sign-in, return to the page that was asked for | Pass: `/audit` → Keycloak → `/audit` |
| Page reload keeps the session (silent check-sso) | Pass |
| Viewer menu | Pass: Overview, Transactions, Investigations |
| Viewer opens `/review` or `/audit` by URL | Pass: "Access denied" page, the API is not called |
| Viewer calls the API directly | Pass: `/me` 200; audit, review queue, approve and runtime counters 403 |
| Missing or forged token | Pass: 401 "Authentication required" |
| Token refused while signed in | Pass: back to `/login` with "Your session has ended", and Sign in returns to the same page |
| Token refresh | Pass: forced refresh gives a new token (access tokens last 300 s) |
| Sign out | Pass: Keycloak session ends; `/overview` afterwards goes to `/login` |
| Reviewer menu | Pass: adds Review Queue; audit and runtime counters 403 |
| Review queue lists Phase 5 cases | Pass: 1 waiting (`seed-fee-001`); the closed case is filtered out; waiting time (7 min) read from Phase 5 history |
| Case details | Pass: root cause and evidence from Phase 4's table, history from Phase 5 |
| Reviewer approves with `FEE_WRITE_OFF` | Pass: Phase 5 case `CLOSED`, actor `reviewer` taken from the token |
| One audit event written | Pass: one `public.audit_records` row: `SYSTEM`, actor `reviewer`, `APPROVE`, `reporting-service`, hashed and RSA-signed |
| Admin menu | Pass: adds Audit Trail; runtime counters 200 |
| Admin sees the event and runs the integrity check | Pass: "PASS (1/1)" |
| Record changed by hand in the database | Pass: check reports "FAIL, first failing record #1"; passes again once restored |
| Admin tries to approve | Pass: 403 (only reviewers decide cases) |

## Found and fixed during the run

1. **401 and 403 reached the browser as "Failed to fetch".** The security filters answered before the MVC CORS
   handling ran, so those replies had no `Access-Control-Allow-Origin` header. The dashboard could not tell
   "sign in again" from "access denied". Fix: `.cors(...)` in the Keycloak security chain, which reuses the existing
   origin list. Test `CorsOnSecurityErrorsTest` (5): 4 fail without the fix, all pass with it.
2. **Docker: the token issuer is not reachable from inside a container.** Tokens say
   `iss=http://localhost:8180/...`, but inside Docker `localhost` is the container itself. Added `OIDC_JWK_SET_URI`:
   keys are fetched from `http://reconiq-keycloak:8080/...` and the issuer is still checked. Test
   `IssuerCheckedDecoderTest` (3).

Full reporting-service suite: 138 tests, 0 failures, 0 skipped (database tests included).

## Still open (not part of 7.9 / 7.10)

| Item | Why it is open |
|---|---|
| "Auto-resolved", "Approved / Rejected" (Review Queue) and "Closed" (Overview, funnel) still say `PHASE5_NOT_PERSISTED` | Phase 5 now stores cases (schema `resolution`). Reporting needs a decision on how to read those counts: Phase 5's API or its tables. |
| Review "Reason" column shows "—" | Phase 5's case list has no reason field. |
| Case details still show the old state just after approve | Cosmetic: the panel also says "This case is no longer in the waiting queue". |
| Anomaly page | Done after this run (part 7.6.4), once Phase 6 was in `main`. |
| Phase 3 → Phase 4 link | Phase 3 does not call Phase 4 yet. In this run, cases were created through Phase 5's API. |
| Docker path in Keycloak mode | Compose settings are in place (`OIDC_JWK_SET_URI`, build args), but this run used jars and the Vite dev server. |
| `npm audit` warnings in the frontend | Not looked at yet. |
| Secrets | Demo passwords are local only (root `.env`, gitignored). Any secret pasted in chat earlier must be rotated. |
