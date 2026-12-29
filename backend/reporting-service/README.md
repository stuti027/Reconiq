# reporting-service (Phase 7)

Read-only REST API behind the ReconIQ dashboard. Port **8095**. The API is defined in
[`docs/phase7-api-contract.md`](../../docs/phase7-api-contract.md).

## Run it

Needs JDK 17 or newer and Maven 3.9+.

```
cd backend/reporting-service
mvn package
java -jar target/reporting-service-0.1.0-SNAPSHOT.jar
```

Check: `curl http://localhost:8095/api/reporting/ping` returns `{"status":"ok"}`.

The service starts without a database. Endpoints that query Postgres fail until it is up.

For a database with the sample data already loaded, see [`dev/README.md`](dev/README.md) (Postgres on port 55432).

The service always runs in UTC (`ReportingApplication.useUtc`); IST is applied explicitly in SQL and in the UI.

## Settings (environment variables)

| Variable | Default | Meaning |
|---|---|---|
| `REPORTING_PORT` | `8095` | HTTP port |
| `REPORTING_DB_URL` | `jdbc:postgresql://127.0.0.1:5432/reconiq_db` | Team database |
| `REPORTING_DB_USER` | `reconiq_reporting` | Read-only role |
| `REPORTING_DB_PASSWORD` | `reporting_readonly_dev` | Its password (local development only) |
| `PHASE2_URL`, `PHASE4_URL`, `PHASE5_URL` | `http://127.0.0.1:8090`, `:8000`, `:8085` | Services whose health and counters are shown |
| `PHASE5_LIST_PATH` | `/api/v1/cases` | Phase 5 case list used by the review queue. It returns every case, so the queue keeps only `PHASE5_LIST_STATE` (`PENDING_REVIEW`) cases and reads each one's waiting time from its history. Details: [`docs/phase7-6.3-review-queue.md`](../../docs/phase7-6.3-review-queue.md) |
| `PHASE8_URL` | `http://127.0.0.1:8092` | Governance service: the audit trail proxy (`/api/reporting/audit`, Page 5) and, when enabled, audit writes |
| `REPORTING_AUDIT_ENABLED` | `false` | When true, a successful review action posts one Phase 8 system event |
| `AUTH_MODE` | `dev` | `dev`: user from the `X-Dev-User: name|ROLE` header. `keycloak`: validate `Authorization: Bearer` JWTs. |
| `OIDC_ISSUER_URI` | unset | Required when `AUTH_MODE=keycloak`. Keycloak issuer, for example `http://localhost:8180/realms/reconiq`. |
| `OIDC_JWK_SET_URI` | unset | Optional, for Docker. Where to fetch Keycloak's signing keys when the issuer address is not reachable from the service, e.g. `http://reconiq-keycloak:8080/realms/reconiq/protocol/openid-connect/certs`. The token's issuer is still checked against `OIDC_ISSUER_URI`. |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | Browser origins allowed to call the API (comma-separated) |

## Authentication

`AUTH_MODE=dev` is the local development mode. The caller is taken from `X-Dev-User: name|ROLE`. A missing header means user `dev` with role `VIEWER`. Keycloak is not contacted, and JWTs are not required.

`AUTH_MODE=keycloak` turns on OAuth2 resource-server security. The service validates bearer JWTs with Spring Security issuer validation against `OIDC_ISSUER_URI`. The issuer URL is not hardcoded. Startup fails if `OIDC_ISSUER_URI` is missing. Unauthenticated requests receive **401**.

Switch modes by setting `AUTH_MODE` and restarting the service. Use `dev` for local header-based workflows. Use `keycloak` when callers send Keycloak access tokens.

### JWT roles

Access tokens must carry realm roles in the `roles` claim as a JSON array of strings:

```json
{ "preferred_username": "asha", "sub": "reviewer-1", "roles": ["REVIEWER"] }
```

Each role name becomes a Spring authority with the `ROLE_` prefix, so `ADMIN`, `REVIEWER`, and `VIEWER` become `ROLE_ADMIN`, `ROLE_REVIEWER`, and `ROLE_VIEWER`. Missing or malformed role claims grant no roles. If `roles` is absent, `realm_access.roles` is used. Identity comes from `preferred_username`, or from `sub` when that claim is absent. `X-Dev-User`, other role headers, and request bodies are ignored in Keycloak mode.

### Local Keycloak

Use the Phase 8 realm `reconiq`. The dashboard client maps realm roles into the access-token `roles` claim. Set `OIDC_ISSUER_URI` to that realm issuer, typically `http://localhost:8180/realms/reconiq`. Assign `ADMIN` or `REVIEWER` as realm roles. A caller with the `VIEWER` role, or with no reporting role, is treated as a viewer for review identity and may call the other reporting APIs once authenticated.

### Access rules in Keycloak mode

| Endpoint | VIEWER | REVIEWER | ADMIN | Unauthenticated |
|---|---|---|---|---|
| `GET /api/reporting/review/queue`, `GET /api/reporting/review/{caseId}/history` | 403 | allowed | allowed | 401 |
| `POST /api/reporting/review/**` | 403 | allowed | 403 | 401 |
| `GET /api/reporting/runtime-counters` | 403 | 403 | allowed | 401 |
| `/api/reporting/audit/**` | 403 | 403 | allowed | 401 |
| `GET /api/reporting/me` (who is signed in, part 7.10) | allowed | allowed | allowed | 401 |
| Other `/api/reporting/**` endpoints | allowed | allowed | allowed | 401 |

These rules are enforced by Spring Security, except the audit row, which `AuditService` enforces itself (in both modes, so a viewer gets 403 in dev mode too); governance-service then checks the forwarded token again. `GET /api/reporting/review/queue` and `GET /api/reporting/review/{caseId}/history` remain available to authenticated callers at the security layer; the review controller still limits those reads to `REVIEWER` and `ADMIN`.

## Code layout

| Package | Owner | Holds |
|---|---|---|
| `common/` | A | Shared types used by every endpoint: `Money`, `Available`, `PageResult`, errors, `CurrentUser` |
| `config/` | A | CORS, dev-mode user |
| `overview/`, `health/`, `transactions/`, `audit/` | A | Pages 1, 2, 5 |
| `investigations/`, `review/` | B | Pages 3, 4 |
| `security/` | B (8.8) | Keycloak token login |

## Read-only database role

`docker/postgres/reporting-readonly.sql` (repo root) creates `reconiq_reporting` with SELECT only on the
`ingestion`, `normalization` and `investigation` schemas, including tables created later. On a running team stack:

```
docker exec -i reconiq-postgres psql -U reconiq_user -d reconiq_db < docker/postgres/reporting-readonly.sql
```

## Docker

The whole dashboard (this service + the frontend image) on top of the team stack, from the repo root:

```
docker compose -f docker-compose.yml -f ai-service/docker-compose.ai-service.yml -f docker-compose.phase7.yml up -d --build
```

Then open http://localhost:5173. Add `-f docker-compose.keycloak.yml` for the login server. Details in the comments of
`docker-compose.phase7.yml`.

This service alone:

```
docker build -t reconiq/reporting-service backend/reporting-service
docker run -p 8095:8095 -e REPORTING_DB_URL=jdbc:postgresql://host.docker.internal:5432/reconiq_db reconiq/reporting-service
```

The image runs as a non-root user (uid 10001).
