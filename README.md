# Salary Advance Service

[![CI](https://github.com/AmartyaKumar11/salary-advance-service/actions/workflows/ci.yml/badge.svg)](https://github.com/AmartyaKumar11/salary-advance-service/actions/workflows/ci.yml)

A REST API where employees request an advance on their salary and admins approve it, disburse it through a (simulated) bank partner, and settle it against payroll.
The focus is on getting money-related state changes right under retries and concurrency: idempotent creates, a row lock that enforces a 40%-of-salary limit, an explicit state machine, and partner timeouts that can be reconciled.

## Tech stack

| Component | Version |
|---|---|
| Java | 21 |
| Spring Boot | 3.5.16 (web, data-jpa, security, validation, actuator) |
| Build | Maven (wrapper included: `mvnw` / `mvnw.cmd`) |
| Database | MySQL 8 (`mysql-connector-j`), schema managed by Flyway (`flyway-core`, `flyway-mysql`) |
| ORM | Hibernate / Spring Data JPA, `ddl-auto: validate` |
| Auth | Spring Security, JWT HS256 via jjwt 0.12.6, BCrypt password hashing |
| Errors | RFC 7807 `ProblemDetail` responses |
| Observability | `X-Request-Id` correlation filter, ECS JSON logs (Spring Boot structured logging) outside dev/test, Micrometer 1.15.12 + Prometheus registry (opt-in `metrics` profile) |
| Tests | JUnit 5, Mockito, MockMvc, `@DataJpaTest`, H2 in MySQL mode, spring-security-test; Testcontainers 1.21.4 with MySQL 8.4 for real-database tests |
| Container | Multi-stage Dockerfile (Maven 3.9.9 build, Temurin 21 JDK runtime), docker-compose with MySQL 8 |

## Architecture

Package-by-feature under `com.example.salaryadvance`:

| Package | Responsibility |
|---|---|
| `auth` | `User` entity, `Role` enum, register/login/refresh/logout (`AuthController`, `AuthService`), login lockout and per-IP cap (`LoginThrottle`, `IpRateLimitTx`), rotating refresh tokens (`RefreshTokenService`, `RefreshTokenTx`) |
| `security` | `JwtService` (issue/parse tokens), `JwtAuthFilter` (Bearer token → `SecurityContext`), 401/403 ProblemDetail handlers, `UserPrincipal` |
| `config` | `SecurityConfig` (stateless filter chain, URL rules, BCrypt), typed properties (`JwtProperties`, `AdminProperties`), dev-profile admin seeding (`AdminSeedRunner`) |
| `common` | `GlobalExceptionHandler`, typed exceptions, paging helpers (`PageRequestFactory`, `PageResponse`) |
| `employer` | Employer CRUD (name, payroll day, active flag) |
| `employee` | Employee profiles linked to a `User` and an `Employer`; admin CRUD and `GET /me` |
| `advance` | Advance requests: idempotent create, 40% limit, state machine, status history |
| `partner` | Disbursement through `PartnerClient` (`SimulatedPartnerClient` implementation), attempt tracking, retry limit, timeout reconciliation |
| `payroll` | Payroll run per employer and month: settles `DISBURSED` → `REPAID`, idempotent per (employer, month); optional cron scheduler |
| `report` | Admin summary: per-employer aggregates and frequent requesters (last 30 days) |
| `observability` | `CorrelationIdFilter` (request id in MDC and `X-Request-Id`), `ManagementPort` (lets `SecurityConfig` recognise the internal actuator port) |

Request flow: Controller (DTO validation + authenticated principal) → Service (`@Transactional`, business rules) → Spring Data repository → DTO record response. Entities are never returned from the API.

Request flow for creating an advance (`POST /api/advances`):

```mermaid
sequenceDiagram
    participant C as Client
    participant F as JwtAuthFilter
    participant AC as AdvanceController
    participant AS as AdvanceService
    participant TX as AdvanceCreateTx (@Transactional)
    participant DB as MySQL

    C->>F: POST /api/advances<br/>Authorization: Bearer jwt<br/>Idempotency-Key: k
    F->>F: verify HS256 signature + expiry,<br/>load user, check role claim
    F->>AC: authenticated UserPrincipal
    AC->>AS: create(userId, key, body)  [@Valid DTO]
    AS->>AS: validate key (1-64 chars)
    AS->>TX: create(...)
    TX->>DB: SELECT employee ... FOR UPDATE
    TX->>DB: find by (employee_id, idempotency_key)
    alt key exists, same fingerprint
        TX-->>AC: existing advance (replay)
        AC-->>C: 200 + Idempotent-Replay: true
    else key exists, different fingerprint
        TX-->>C: 422 ProblemDetail
    else new key
        TX->>DB: SUM(outstanding amounts)
        alt outstanding + amount > 40% salary
            TX-->>C: 422 ProblemDetail
        else within limit
            TX->>DB: INSERT advance (REQUESTED) + status history
            TX-->>AC: new advance
            AC-->>C: 201 Created + Location
        end
    end
    Note over AS,DB: Unique-key race on insert -> AdvanceService re-reads<br/>in a new transaction and returns it as a replay
```

## Design decisions

**Idempotent create with a request fingerprint.** `POST /api/advances` requires an `Idempotency-Key` header. Each advance stores the key plus a SHA-256 fingerprint of `employeeId|amount|trimmed reason` (`AdvanceFingerprint`). A repeat with the same key and the same fingerprint returns the original advance with `200` and `Idempotent-Replay: true`. The same key with a different payload returns `422`, so a key cannot be silently reused for a different request. The database enforces `UNIQUE(employee_id, idempotency_key)` as a backstop. If two identical requests race past the lookup, the loser's insert fails, and `AdvanceService` re-reads the winner in a new transaction (`AdvanceIdempotencyLookup`, `REQUIRES_NEW`) and returns it as a replay.

**Pessimistic lock for the 40% limit.** The rule is: the sum of outstanding advances (`REQUESTED`, `APPROVED`, `DISBURSEMENT_PENDING`, `DISBURSED`) plus the new amount must not exceed 40% of monthly salary. That is a read-then-write check across multiple rows, which an optimistic version on any single row cannot protect. `AdvanceCreateTx` therefore takes `SELECT ... FOR UPDATE` on the employee row (`EmployeeRepository.findByUserIdForUpdate`, `PESSIMISTIC_WRITE`) before summing. Concurrent creates for the same employee queue behind each other, while different employees don't contend. The locking read is deliberately the first statement in the transaction: under MySQL `REPEATABLE READ` the snapshot is taken at the first plain read, so a plain read before the lock would let the outstanding sum miss an advance committed by the request we waited on. `AdvanceConcurrencyTest` (H2) covers two parallel requests that are each within the limit but together exceed it: exactly one succeeds. `AdvanceLimitRaceMySqlTest` runs 8 concurrent requests on real MySQL; it fails on the old plain-read-before-lock order and passes with the fix.

**`@Version` for status changes.** `AdvanceRequest` has a `@Version` column. Admin status transitions (`AdvanceStatusTx`, `DisbursementTx`) load, validate against `AdvanceStateMachine`, and `saveAndFlush`. If two admins change the same advance concurrently, the second write fails with an optimistic-lock exception, which maps to `409 Concurrent update`. Status changes are single-row and rarely contended, so optimistic locking avoids holding locks. Lock-wait timeouts and deadlocks (`PessimisticLockingFailureException`, including `CannotAcquireLockException`) also map to `409` (`Lock conflict`): the transaction rolled back whole, so the request is safe to retry, and clients get one "concurrency conflict, retry" status.

**Bank call outside the database transaction.** Disbursement is split into three steps (`DisbursementService.start`):
1. `DisbursementTx.markPending` commits `DISBURSEMENT_PENDING` and a `PENDING` attempt row with a unique partner reference (`<advanceId>-<attemptNo>`).
2. `PartnerClient.disburse` is called with no transaction open, so a slow or hung partner call cannot hold row locks or a pooled connection.
3. `DisbursementTx.applyPartnerResult` records `SUCCESS` → `DISBURSED` or `FAILURE` → `DISBURSEMENT_FAILED` (retryable, at most 3 attempts). A `TIMEOUT` leaves the advance in `DISBURSEMENT_PENDING`, and an admin resolves it with `POST /api/admin/advances/{id}/reconcile`, which asks the partner for the final outcome by reference rather than paying again.

**Idempotent payroll runs.** `UNIQUE(employer_id, payroll_month)` makes a run happen once per employer and month. `PayrollRunTx` inserts the run row *first*, before touching any advance, so a concurrent run blocks on that unique key while holding no other locks, then fails with a duplicate and rolls back having changed nothing. `PayrollService` is deliberately not transactional: it catches that duplicate *outside* the failed transaction and returns the winner's stored summary with `replay: true`. Catching inside the same transaction does not work, because the Hibernate session is unusable after a failed flush.

**Stateless JWT.** Tokens are HS256, signed with `JWT_SECRET` (the app refuses to start without at least 32 bytes, in every profile; the `test` profile supplies a fixed secret in `application-test.yml`). They carry `sub` (user id) and `role`, and expire after 15 minutes. There is no server-side session, and sessions are configured as `STATELESS`. CSRF is disabled because there is no cookie to ride on. On every request `JwtAuthFilter` loads the user from the database and ignores the token if its `role` claim no longer matches. That means a role change takes effect immediately, at the cost of one lookup per request. The trade-off: an access token cannot be revoked before it expires (15 minutes). Longer sessions use a refresh token (below), which *can* be revoked.

**Refresh tokens (Phase 3).** Login returns `accessToken` and an opaque 256-bit `refreshToken`, shown once and stored only as a SHA-256 hash in `refresh_tokens`. `POST /api/auth/refresh` locks the token row (`SELECT ... FOR UPDATE`), revokes it and issues a new pair in the same *family* (one login session). Presenting a token that was already rotated or logged out revokes the whole family and returns 401, so a stolen token is cut off as soon as either party uses a stale copy. All failure causes return the same 401 body. The DB work is in `RefreshTokenTx` (a separate bean, same pattern as `AdvanceCreateTx`).

**Login throttling (Phase 3).** Each login first records an attempt row for `(normalized email, client IP)` and only then checks the password; success deletes the rows. Five unresolved attempts in 15 minutes return `429` with `Retry-After`, even for the correct password. Unknown emails are throttled and timed like real ones (a dummy BCrypt check), so the response never reveals whether an account exists. Separately, `/api/auth/**` is capped at 30 requests per minute per IP. State lives in MySQL (`login_attempts`, `auth_ip_hits`); there is no Redis. The client IP is the socket address; behind a reverse proxy set `server.forward-headers-strategy` and trusted proxies, or every user shares the proxy's address.

## Known limitations

- **Simulated bank partner.** `SimulatedPartnerClient` decides outcomes with a seeded random generator, using the configured failure and timeout rates, and keeps them in memory. There is no real payment integration, and after a restart an earlier `TIMEOUT` cannot be reconciled (`Unknown partner reference`).
- **Access tokens are not revocable.** Logout and reuse detection end the refresh session; an already-issued access token still works until it expires (15 minutes). There is no device list and no absolute session lifetime (refresh tokens slide for as long as they are used).
- **Auth throttling is single-instance MySQL state.** Not distributed rate limiting, not tuned for high request rates (one DB write per `/api/auth/**` request). See `docs/decisions.md` for what is not proven.
- **Real-MySQL tests need Docker locally.** The default local build runs on H2 in MySQL mode (Hibernate `create-drop`, no Flyway). The Testcontainers suite, which covers InnoDB locking, REPEATABLE READ snapshots and the Flyway migrations, runs locally only with `-Pmysql-tests` or `-Pall-tests`. CI runs both suites (`-Pall-tests`).
- **No access log or distributed tracing.** The request id is in the MDC, so it appears on every line the app logs during a request, but the app itself writes few log lines per request at INFO. There is no tracing (Micrometer Tracing/OpenTelemetry) and the id is not propagated to the bank partner.
- **Deployment not verified.** The Docker Compose stack runs locally (verified 2026-12-05), but no production or cloud deployment has been tested.

Advance lifecycle:

```
REQUESTED ──► APPROVED ──► DISBURSEMENT_PENDING ──► DISBURSED ──► REPAID
    │                          ▲        │
    ▼                          │        ▼
 REJECTED                      └── DISBURSEMENT_FAILED   (max 3 disbursement attempts)
```

## Running locally

### 1. Prerequisites

- JDK 21 on `PATH` / `JAVA_HOME`
- MySQL 8.0+ running locally (or use Docker Compose, below)

### 2. Create the database and user

```sql
CREATE DATABASE salary_advance CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'salary_app'@'localhost' IDENTIFIED BY '<your-dev-password>';
GRANT ALL PRIVILEGES ON salary_advance.* TO 'salary_app'@'localhost';
FLUSH PRIVILEGES;
```

Flyway creates the tables on first start (`src/main/resources/db/migration/V1..V3`).

### 3. Configure environment variables

Copy the example and fill in real values. `.env` is gitignored, and the `dev` profile loads it automatically via `spring.config.import: optional:file:.env[.properties]`.

```bash
cp .env.example .env        # Windows: copy .env.example .env
```

| Variable | Required | Default (dev profile) | Purpose |
|---|---|---|---|
| `DB_URL` | no | `jdbc:mysql://localhost:3306/salary_advance?serverTimezone=UTC&allowPublicKeyRetrieval=true&useSSL=false` | JDBC URL |
| `DB_USERNAME` | no | `salary_app` | DB user |
| `DB_PASSWORD` | **yes** | none | DB password |
| `JWT_SECRET` | **yes** | none | HS256 signing key, at least 32 bytes. The app refuses to start without it (outside the `test` profile) |
| `ADMIN_EMAIL` | no | `admin@example.com` | Admin seeded on dev startup if no admin exists |
| `ADMIN_PASSWORD` | **yes** for seeding | none | Admin password; seeding is skipped if blank |
| `PARTNER_SIMULATED_FAILURE_RATE` / `PARTNER_SIMULATED_TIMEOUT_RATE` | no | `0.0` | Simulated bank behaviour (0.0–1.0) |
| `PAYROLL_SCHEDULER_ENABLED` | no | `false` | Enable the daily payroll cron (`0 0 6 * * *`, UTC) |
| `APP_JWT_EXPIRATION_SECONDS` | no | `900` | Access-token lifetime |
| `APP_AUTH_REFRESH_EXPIRATION_SECONDS` | no | `604800` | Refresh-token lifetime (7 days) |
| `APP_AUTH_MAX_FAILED_LOGINS` / `APP_AUTH_FAILED_LOGIN_WINDOW_SECONDS` | no | `5` / `900` | Lockout threshold and window per email+IP |
| `APP_AUTH_IP_MAX_REQUESTS` / `APP_AUTH_IP_WINDOW_SECONDS` | no | `30` / `60` | Cap on `/api/auth/**` per client IP |
| `APP_AUTH_CLEANUP_ENABLED` | no | `false` | Hourly purge of expired auth rows (cron `APP_AUTH_CLEANUP_CRON`) |
| `MANAGEMENT_PORT` | no | `8081` | Internal actuator port, used only with the `metrics` profile (see Observability) |

Generate a JWT secret with, for example, `openssl rand -base64 48`.

`application-example.properties` lists every setting with placeholder values for reference. The app does not load it.

### 4. Run

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

The API listens on `http://localhost:8080`. Health check: `GET /actuator/health`.

In the `dev` profile only, interactive API docs are served by springdoc-openapi:
- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`

Log in via `POST /api/auth/login`, click **Authorize**, and paste the `accessToken` (bearer JWT). In any other profile the docs are disabled and these paths require authentication.

`requests.http` (VS Code REST Client / IntelliJ HTTP client) walks the happy path end to end.

### Docker Compose (alternative)

Uses the values in `.env`:

```bash
docker compose up --build    # MySQL 8 + app; app waits for MySQL healthcheck
docker compose down
```

MySQL is published on host port `3307` by default (override with `MYSQL_HOST_PORT`) so it does not clash with a local MySQL. The app runs with the `dev` profile, so Swagger UI is available at `http://localhost:8080/swagger-ui.html`.

**Verified 2026-12-05:** `docker compose up --build` builds and starts both containers, Flyway applies V1–V3 on MySQL 8, and `GET http://localhost:8080/actuator/health` returns `200 {"status":"UP"}` (details in `docs/decisions.md`).

## REST endpoints

All paths except `/api/auth/**` and `/actuator/health|info` require `Authorization: Bearer <jwt>`. `/api/admin/**` requires role `ADMIN`. Errors are returned as `application/problem+json`. `/api/auth/**` is limited to 30 requests per minute per client IP (429 + `Retry-After`).

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/auth/register` | public | Register a user with role `EMPLOYEE` (email, password ≥ 8 chars) → 201 |
| POST | `/api/auth/login` | public | Exchange email/password for `{accessToken, refreshToken, tokenType, expiresInSeconds}` (access 15 min, refresh 7 days). 401 bad credentials; 429 + `Retry-After` after 5 failed attempts per email+IP in 15 min |
| POST | `/api/auth/refresh` | public | Body `{refreshToken}`. Rotates it and returns a new token pair. 401 for unknown, expired, revoked or reused tokens (reuse also revokes the whole session) |
| POST | `/api/auth/logout` | public | Body `{refreshToken}`. Revokes that token's session; always 204 (idempotent) |
| GET | `/api/employees/me` | authenticated | Caller's own employee profile (404 if none) |
| POST | `/api/advances` | authenticated (needs employee profile) | Request an advance. Requires `Idempotency-Key` header (1–64 chars). 201 on create; 200 + `Idempotent-Replay: true` on replay; 422 if same key with different payload or the 40% limit is exceeded |
| GET | `/api/advances` | authenticated | Paged list. Employees see their own; admins see all and can filter by `status`, `employeeId`. Params `page`, `size` (1–100), `sort=field,asc|desc` |
| GET | `/api/advances/{id}` | authenticated | Advance detail with status history (employees: own only, otherwise 404) |
| PATCH | `/api/admin/advances/{id}/status` | ADMIN | Transition status (`APPROVED`, `REJECTED`, `REPAID`, or `DISBURSEMENT_PENDING` to trigger partner disbursement). Illegal transitions → 409 |
| POST | `/api/admin/advances/{id}/reconcile` | ADMIN | Resolve a `TIMEOUT` disbursement attempt via partner lookup |
| POST | `/api/admin/employers` | ADMIN | Create employer (`name`, `payrollDay` 1–28) |
| GET | `/api/admin/employers` | ADMIN | Paged list, filter `active` |
| GET | `/api/admin/employers/{id}` | ADMIN | Get employer |
| PATCH | `/api/admin/employers/{id}` | ADMIN | Partial update (`name`, `payrollDay`, `active`) |
| POST | `/api/admin/employees` | ADMIN | Create employee profile for an existing user (`userId`, `employerId`, `employeeCode`, `fullName`, `monthlySalary`) |
| GET | `/api/admin/employees` | ADMIN | Paged list, filters `employerId`, `active` |
| PATCH | `/api/admin/employees/{id}` | ADMIN | Partial update (`monthlySalary`, `active`, `fullName`) |
| POST | `/api/admin/payroll-runs/{employerId}` | ADMIN | Body `{"month":"YYYY-MM"}`. Settles that employer's `DISBURSED` advances to `REPAID`; replays return the stored summary with `replay: true` |
| GET | `/api/admin/reports/summary` | ADMIN | Per-employer counts/totals by status and frequent requesters in the last 30 days (`minRequests`, default 2) |
| GET | `/actuator/health` | public | Health check |
| GET | `/actuator/info` | public | App info |

## Observability

**Request id.** `CorrelationIdFilter` runs before Spring Security. It accepts a client `X-Request-Id` if it matches `[A-Za-z0-9._-]{1,64}`, otherwise generates a UUID. It puts the id in the MDC as `requestId`, returns it in the `X-Request-Id` response header (on errors and 401s too), and clears the MDC when the request ends.

**Logs.** By default, i.e. in every profile except `dev` and `test`, console logs are JSON in Elastic Common Schema format (Spring Boot structured logging). The MDC `requestId` is a top-level field:

```json
{"@timestamp":"...","log":{"level":"DEBUG","logger":"org.springframework.security.web.FilterChainProxy"},"message":"Securing GET /api/advances","requestId":"verify-json-1","ecs":{"version":"8.11"}}
```

`dev` and the test profiles keep readable lines, with the id in brackets: `... [649f8e30-...] o.s.api.AbstractOpenApiResource : ...`.

**Metrics** (off by default). Activate the `metrics` profile (`SPRING_PROFILES_ACTIVE=metrics`, or `dev,metrics`):
- Actuator, including `health` and `info`, moves to a separate management port, `MANAGEMENT_PORT` (default `8081`), and `/actuator/prometheus` is exposed there.
- Keep that port on an internal network only; never publish it.
- `SecurityConfig` permits the management port without a JWT (for scrapers) and always denies `/actuator/prometheus` on the application port.

Custom counters:

| Prometheus series | Meaning |
|---|---|
| `salaryadvance_advances_creations_total` | New advances created (replays excluded) |
| `salaryadvance_advances_replays_total` | Create requests answered from an existing advance (same Idempotency-Key) |
| `salaryadvance_advances_limit_rejections_total` | Create requests rejected by the 40% limit |
| `salaryadvance_disbursement_outcomes_total{stage, outcome}` | Partner answers applied; `stage` = `disburse`/`reconcile`, `outcome` = `success`/`failure`/`timeout` |

Counters are incremented only after the relevant transaction has committed. The creation counter is not called `..._created` because Prometheus/OpenMetrics reserves the `_created` suffix and the client strips it.

## Tests

There are two suites, split by the JUnit tag `mysql`:

```bash
./mvnw clean verify                  # fast suite: H2 (MySQL mode), no Docker or env vars needed
./mvnw clean verify -Pmysql-tests    # real MySQL 8.4 via Testcontainers only (needs Docker)
./mvnw clean verify -Pall-tests      # both (this is what CI runs)
```

CI uploads `target/surefire-reports/` as an artifact when the build fails.

**Fast suite (H2, `test` profile):** the JWT service, auth endpoints, login lockout and the per-IP cap (with a controllable `Clock`), refresh rotation/expiry/reuse/logout, auth cleanup, the advance state machine, idempotent create and replay, the 40% limit, repository queries and constraints, disbursement success/failure/retry/timeout/reconcile, payroll idempotency (including the concurrent-loser path), reporting aggregates, the correlation-id filter, business counters, and Prometheus exposure (never on the application port).

**Real-MySQL suite (`mysql-it` profile, classes ending in `MySqlTest`):** these extend `AbstractMySqlIntegrationTest`, which starts one `mysql:8.4` container per JVM and shares it, and one Spring context, across all classes. Flyway runs and Hibernate validates, exactly as in production. They cover:
- **The stale-snapshot limit race:** 8 concurrent creates with different keys against a 4,000.00 limit. Exactly 4 are accepted; the old lock-after-read code accepted all 8 (see `docs/study/phase-1.md`).
- **Same-key concurrent creates:** exactly one advance and one history row; every other call is a replay with the same id.
- **Concurrent status changes on one advance:** one `200`, one `409 Concurrent update` from `@Version`; `version` is 1 and there is one history row.
- **Concurrent first payroll runs:** one run row, each advance settled once. A deterministic variant blocks the service on an uncommitted winner row and checks the duplicate-key path returns the winner's summary and changes nothing.
- **Refresh rotation race:** 8 concurrent refreshes of one token yield exactly one 200 and seven 401; the family ends with two linked, revoked rows. Removing the row lock makes it fail 5/5 (2-4 successes), see `docs/study/phase-3-auth.md`.
- **Parallel lockout:** 20 simultaneous wrong guesses for one email+IP never get more than 5 password checks.
- **Flyway:** V1–V5 on a fresh database with `ddl-auto=validate`, and an upgrade from V1 with legacy data through V2's `employer_name` → `employers` migration and V4.

## Further reading

- `SPEC.md`: full functional specification
- `docs/decisions.md`: decisions not covered by the spec
