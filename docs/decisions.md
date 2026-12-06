# Decisions (not covered by SPEC.md)

- Spring Boot **3.5.16**: Initializr no longer offers 3.5.x; hand-wrote pom against newest 3.5 patch on Maven Central.
- jjwt **0.12.6**: newest 0.12.x release (SPEC pins 0.12.x, not 0.13).
- `spring.config.import: optional:file:.env[.properties]` in `application-dev.yml` so a plain KEY=value `.env` loads without exporting vars in the shell.

- Entity @Table(uniqueConstraints=...) on AdvanceRequest so H2 create-drop enforces the same unique key as Flyway for repository tests.
- `request_fingerprint` uses columnDefinition=CHAR(64) so Hibernate validate matches Flyway CHAR (not VARCHAR).

- ConflictException maps duplicate email to 409 (SPEC auth rule; not listed in section 7 exception set).
- Exclude UserDetailsServiceAutoConfiguration; auth is JWT-only, no in-memory default user.
- Force Jwts.SIG.HS256 so long secrets do not silently upgrade to HS512.

- AdvanceCreateTx separate bean so @Transactional apply on create (avoid self-invocation).
- AdvanceIdempotencyLookup uses REQUIRES_NEW for unique-constraint race recovery reads.

- spring.jackson.deserialization.fail-on-unknown-properties=true so PATCH with unknown fields returns 400.

- Docker Compose config validated (docker compose config); container run not verified because Docker Desktop engine was not running.

- Payroll column named payroll_month (not month) because H2 treats month as reserved in MySQL mode.

## Real MySQL verification (V2/V3) — 2026-10-29

Verified against localhost MySQL 8 `salary_advance` with Flyway on and Hibernate `ddl-auto=validate`:

- Flyway V1–V3 applied successfully after DROP/CREATE; `flyway_schema_history` success=1 for versions 1–3.
- `employees.employer_id` present; `employer_name` gone; unique index `(employer_id, employee_code)`.
- `advance_requests` / `advance_status_history` ENUMs include `DISBURSEMENT_PENDING` and `DISBURSEMENT_FAILED`.
- End-to-end REST: admin/employee auth, employer+employee, idempotent advance create/replay/mismatch 422, 40% limit 422, partner SUCCESS / FAILURE→retry SUCCESS / TIMEOUT→reconcile SUCCESS, payroll run + replay, report summary, illegal transition 409.

Fixes found during this pass (not migration edits — V2/V3 already applied):

- `PayrollRun.payroll_month` needs `columnDefinition = "CHAR(7)"` or Hibernate validate fails on MySQL CHAR vs VARCHAR.
- `SimulatedPartnerClient.lookup` after TIMEOUT must settle to SUCCESS/FAILURE; returning TIMEOUT forever stuck reconcile.

- `application-dev.yml` gives local-dev defaults only for non-secret values (DB_URL, DB_USERNAME, ADMIN_EMAIL); DB_PASSWORD, JWT_SECRET and ADMIN_PASSWORD have no default so a missing secret fails fast instead of running on a value committed to a public repo.
- `application-example.properties` at the repo root (not in `src/main/resources`) so it documents every setting without being packaged into the jar.

## Docker Compose verified — 2026-12-05

- **Verified.** `docker compose up --build` built the image, MySQL 8 became healthy on host port 3307, Flyway applied V1–V3 (`Successfully applied 3 migrations ... now at version v3`), the app started (`Started SalaryAdvanceApplication in 5.665 seconds`) and seeded the admin. `GET http://localhost:8080/actuator/health` returned HTTP 200 `{"status":"UP"}`. In the container (dev profile), `/v3/api-docs` and `/swagger-ui/index.html` also returned 200.
- Before it worked, two environment repairs were needed (not project changes): restart Docker Desktop, and `docker builder prune -af`, because the earlier disk-full crash had left corrupted build-cache snapshots (`failed to stat parent: stat .../overlayfs/snapshots/1406/fs: no such file or directory`).
- **Dockerfile fix:** the runtime stage now uses `eclipse-temurin:21-jdk-jammy` instead of `21-jre-jammy`. The first successful build crashed at startup with `IllegalArgumentException: No implementation of the random number generator algorithm "L64X128MixRandom" is available`: the Temurin JRE image omits the `jdk.random` module that `SimulatedPartnerClient` needs. The tests could not catch this because they run on a full JDK. The trade-off is a larger image; a `jlink` runtime with `jdk.random` would be smaller but needs its own verification.

## Docker Compose run attempt (earlier) — 2026-12-05

- **Not verified at that time.** `docker compose up --build` failed before the build ran, at `WORKDIR /workspace`: `failed to solve: Internal: write /var/lib/docker/buildkit/containerd-overlayfs/metadata_v2.db: input/output error`. `docker system df` also failed with containerd blob `input/output error`. Root cause: the host C: drive was 100% full (0 B free), so Docker Desktop's VM disk (`docker_data.vhdx`, ~40 GB on C:) could not write. This is an environment problem, not a project problem; `/actuator/health` was never reached.
- Compose fixes made anyway (validated with `docker compose config`, not with a run):
  - MySQL host port changed from fixed `3306` to `${MYSQL_HOST_PORT:-3307}`: a local MySQL already listened on 3306, so the old mapping would fail to bind. The app connects over the compose network (`mysql:3306`) and does not need the host port.
  - `MYSQL_USER` now comes from `${DB_USERNAME}` instead of a hardcoded `salary_app`, so the container creates the same user the app logs in with.
- To verify: free space on C: (or move Docker Desktop's disk image location to D: in Settings → Resources), then run `docker compose up --build` and `curl http://localhost:8080/actuator/health` (expect `{"status":"UP"}`).

## springdoc-openapi

- springdoc-openapi-starter-webmvc-ui **2.10.1**: newest 2.x, built against Spring Boot 3.5.16 (3.x targets Boot 4). Docs are disabled in `application.yml` and enabled in `application-dev.yml`; `SecurityConfig` permits `/v3/api-docs/**` and `/swagger-ui/**` only when the `dev` profile is active.

## Phase 0 fixes — 2026-12-05

- **V4 migration** replaces the system actor's password hash (V2 shipped the public BCrypt hash of `password`) with the hash of a random 64-char secret generated once and never stored; nobody can log in as it. New migration rather than editing V2, because V2 is already applied (Flyway checksums).
- **Lock first in `AdvanceCreateTx`:** `findByUserIdForUpdate` replaces `findByUserId` + `findByIdForUpdate`. Under MySQL REPEATABLE READ the read view is created at the first non-locking read, so the old plain read before the lock froze a snapshot that could miss advances committed by the transaction we waited on. `findByIdForUpdate` was removed (no remaining caller).
- **Payroll loser path caught outside the transaction:** `PayrollService` (no `@Transactional`) wraps `PayrollRunTx`. The old in-transaction catch failed with `org.hibernate.AssertionFailure: ... null identifier (this can happen if the session is flushed after an exception occurs)` (a 500), reproduced by `PayrollServiceTest.concurrentLoserReturnsWinnersSummaryAndLeavesNoPartialSettlement` before the fix.
- **Claim-first insert, not REQUIRES_NEW:** the run row is inserted first inside the settling transaction. A REQUIRES_NEW insert would commit the claim separately, so a crash between claim and settlement would leave a permanent "0 settled" run that every replay returns. Claim-first also avoids a MySQL deadlock in the old order: the loser's history inserts took FK shared locks on advance rows before blocking on the unique key, while the winner needed exclusive locks on those rows.
- **Re-read after the duplicate, no retry loop:** InnoDB reports the duplicate only after the conflicting transaction commits (if it rolls back, our insert succeeds), so the winner's row is visible to a fresh read. If it is somehow not found, the original exception is rethrown.
- **`runForPayrollDay` no longer one transaction:** each employer is settled in its own transaction (required, since the duplicate catch must sit outside the run's transaction). An exception still stops the loop, but employers already processed stay committed instead of all rolling back.
- **Lock-wait/deadlock → 409, not 503:** `PessimisticLockingFailureException` (incl. `CannotAcquireLockException`) maps to `409 Lock conflict`. Same status as the existing optimistic-lock conflict, so clients have one "concurrency conflict, safe to retry" signal; 503 would suggest the server is unavailable rather than that this request collided. Retrying `POST /api/advances` is safe because of the idempotency key.
- **JWT secret required in every profile:** the hardcoded fallback in `JwtService` is gone (along with its `Environment` dependency). SPEC §6 only demanded this outside `test`; `application-test.yml` already supplies a fixed secret, so tests are unaffected and a misconfigured test profile now fails fast instead of silently using a secret baked into main code.
- **Dead code removed:** duplicate `LIMIT_RATIO`/`OUTSTANDING`/`wouldExceedLimit` and unused `UserRepository` in `AdvanceService`; the limit boundaries are now tested against the real check in `AdvanceCreateTxUnitTest`. No-op catch/rethrow in `AdvanceStatusTx`; identical branches in `AdminPayrollController.run`.
- **V4 verified on MySQL 8** (compose volume previously at v3): `Successfully applied 1 migration to schema salary_advance, now at version v4`, app started with `ddl-auto=validate`, and `POST /api/auth/login` as `system@salary-advance.local` / `password` returned 401. Payroll run then replay on MySQL returned the same run id with `replay:false`, then `replay:true`. The real-MySQL concurrency behaviour of the lock-first fix is **not run** yet (Phase 1).

## Phase 1 real-database tests — 2026-12-05

- **Testcontainers 1.21.4** (`org.testcontainers:mysql`, test scope), the version managed by the Spring Boot 3.5.16 BOM; no override, so Boot upgrades keep it compatible.
- **Image `mysql:8.4`**: the current 8.x LTS line, and the same major/minor as the compose image (`mysql:8`, which resolved to 8.4.13 locally).
- **Singleton container + `@DynamicPropertySource`** in `AbstractMySqlIntegrationTest`: one container per JVM (Ryuk cleans it up) instead of `@Container` per class, which would restart MySQL and evict the cached Spring context for every class. Measured: the first MySQL test class took ~24 s (container + context), the others ~1 s each.
- **Tag `mysql`, excluded by default; profiles `mysql-tests` and `all-tests`**: `./mvnw clean verify` stays Docker-free and fast for local runs and the current CI job. Empty `groups`/`excludedGroups` mean "no filter" (`none` in a JUnit tag expression means "untagged", so it cannot be used as a no-op).
- **Separate `mysql-it` profile** (src/test/resources), not `test`: `test` forces H2 + `create-drop` + no Flyway, which would defeat the point. `mysql-it` keeps Flyway and `ddl-auto=validate` from `application.yml`.
- **Deterministic interleavings via real row locks**, not sleeps: a raw JDBC transaction holds `SELECT ... FOR UPDATE` (or an uncommitted unique key), and the test waits until MySQL reports the expected number of lock waits before releasing it.
- **Lock waits read from `performance_schema.data_lock_waits`, not `information_schema.innodb_trx`**: with 50 ms polling, `innodb_trx` never showed the two blocked UPDATEs even though `SHOW FULL PROCESSLIST` had both in state `updating` (the InnoDB INFORMATION_SCHEMA tables are served from a cache). `performance_schema` reported them immediately.
- **Stale-snapshot race proof**: `AdvanceLimitRaceMySqlTest` (8 × 1000.00 against a 4000.00 limit, repeated 5 times) failed 5/5 with the old plain-read-before-lock order (`expected: 4000.00 but was: 8000.00`, all 8 accepted) and passes 5/5 with Phase 0's lock-first fix. The temporary revert was a 4-line patch, restored from a backup with `git diff` confirmed empty. Details in `docs/study/phase-1.md`.
- **Flyway upgrade test uses a throwaway database** in the same container (created and dropped as root), so migrating from V1 with legacy rows never disturbs the shared schema.
- **Not run:** the MySQL suite in CI (planned for Phase 2), and any MySQL version other than 8.4.

## Phase 2 operations basics — 2026-12-05

- **CI runs `-Pall-tests`** (H2 + Testcontainers MySQL): `ubuntu-latest` has Docker, so the real-DB suite gates every push. Surefire reports are uploaded with `actions/upload-artifact@v4` only `if: failure()`, kept 14 days. The local default build stays H2-only so it works without Docker.
- **Items 2 and 3 were already done before Phase 0** (compose verified 2026-12-05, springdoc 2.10.1 dev-only); they were re-verified on the Phase 2 code (below) rather than reimplemented.
- **Correlation id filter at `Ordered.HIGHEST_PRECEDENCE`**, ahead of Spring Security, so 401/403 responses and security logs carry the id. Header `X-Request-Id`, MDC key `requestId`. Client ids accepted only if they match `[A-Za-z0-9._-]{1,64}`, because they are written into logs (no log injection or unbounded values); otherwise a UUID is generated. MDC cleared in `finally` because servlet threads are pooled.
- **Structured logging via Spring Boot's built-in `logging.structured.format.console: ecs`**: no extra dependency (logstash-logback-encoder not needed). ECS over logstash/GELF because it is a documented, widely ingested schema. Default (base `application.yml`) is JSON; `dev`, `test` and `mysql-it` set it to `""` for readable lines. "Non-dev" was read as "deployed": test output stays readable on purpose.
- **`logging.pattern.correlation: "[%X{requestId:-}] "`** puts the id into the plain-text pattern too.
- **Prometheus registry `micrometer-registry-prometheus` 1.15.12** (Boot-managed; pulls Prometheus Java client 1.3.10). Disabled by default (`management.prometheus.metrics.export.enabled=false`, exposure stays `health,info`).
- **Opt-in `metrics` profile on a separate management port** (`MANAGEMENT_PORT`, default 8081). A Prometheus scraper cannot use 15-minute JWTs, so the endpoint is unauthenticated on an internal port instead of authenticated on the public one. Side effect: `health`/`info` move to that port too under this profile.
- **`ManagementPort` + `SecurityConfig`**: the port actually bound by the management child server is captured from `WebServerInitializedEvent` (namespace `management`), so random ports in tests work. Requests on that port are permitted; `/actuator/prometheus` is `denyAll()` on any other port, so mis-set exposure properties cannot make metrics public.
- **Counters per feature (`advance/AdvanceMetrics`, `partner/DisbursementMetrics`)** instead of one shared metrics class: a shared class would need `partner.PartnerOutcome` while `partner` uses it, a package cycle that Phase 7's ArchUnit rule would reject. All counters are registered eagerly (0 instead of "no data").
- **Counters incremented in the non-transactional orchestrators** (`AdvanceService.create`, `DisbursementService.start/reconcile`) after the `*Tx` call returns, i.e. after commit: a rolled-back create is never counted.
- **`AdvanceLimitExceededException extends BusinessRuleViolationException`**: still the same 422 ProblemDetail, but countable separately from the minimum-amount rule.
- **Counter name `salaryadvance.advances.creations`, not `...created`**: the first attempt exported as `salaryadvance_advances_total` because the Prometheus 1.x client strips the reserved OpenMetrics `_created` suffix (caught by `PrometheusExposureTest`).
- **Verified for real (2026-12-05):**
  - `docker compose up --build` (dev profile): `/actuator/health` 200 `{"status":"UP"}`; `X-Request-Id: compose-check-1` echoed; unauthenticated `/api/advances` 401 with a generated UUID in `X-Request-Id`; `/v3/api-docs` 200; `/actuator/prometheus` on 8080 401; dev log lines show `[<uuid>]`.
  - Built jar with `SPRING_PROFILES_ACTIVE=metrics`, `SERVER_PORT=8090`, `MANAGEMENT_PORT=8091` against the compose MySQL: every log line JSON (0 non-JSON lines); with `LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_SECURITY=DEBUG`, in-request lines carried `"requestId":"verify-json-1"`; `8091/actuator/health` 200, `8091/actuator/prometheus` 200 with all 9 `salaryadvance_*` series; `8090/actuator/prometheus` 401; `8090/actuator/health` 404 (moved to the management port).
  - Note: Tomcat initialises the DispatcherServlet before running filters, so the one-time "Initializing Servlet" lines correctly have no `requestId`. Env-var logger levels are lowercased by Boot, so only package-level loggers can be set that way.
- **Not run:** the updated CI workflow on GitHub (the branch has not been pushed); scraping by a real Prometheus server; compose with the `metrics` profile.

Still not verified: free-tier Render/production deploy; partner rates via Maven `-Dspring-boot.run.jvmArguments` with multiple `-D` (space-split); use env vars `PARTNER_SIMULATED_*` instead.

## Phase 3 auth: lockout and refresh tokens — 2026-12-06

- **Scope change:** `SPEC.md` and `AGENTS.md` listed refresh tokens as out of scope. The owner asked for them (and login rate limiting) explicitly, so both lines were amended. No Redis or other new infrastructure; state is MySQL via Flyway **V5** (`login_attempts`, `auth_ip_hits`, `refresh_tokens`). No new dependencies.
- **Reserve-then-check lockout:** a `login_attempts` row is inserted *before* BCrypt runs, then the count is re-read in a **new** transaction (MySQL REPEATABLE READ would otherwise serve a stale snapshot, the same trap as Phase 0). Check-then-act would let a parallel burst all pass the limit. Success deletes the rows. The table therefore holds "unresolved attempts", not only failures.
- **Burst rows are kept, not released:** a first version deleted its own row when over the limit. On real MySQL that left the pair unlocked after a burst and produced responses that were neither 401 nor 429 (statuses not captured; I removed the release without diagnosing them). Keeping the rows arms the lock. Cost: in a burst of 20 identical guesses nearly all get 429 and only 0-1 password checks run (observed `{429=20}` x4, `{401=1, 429=19}` x1).
- **Lockout key is (normalized email, client IP), not email alone:** a locked-out attacker cannot lock the real owner out from another IP. The price is that a botnet with many IPs gets 5 guesses per IP; the per-IP cap does not stop that.
- **Locked means locked:** while locked even the correct password gets 429 (otherwise the lock would not stop guessing). `Retry-After` is the time until the oldest counted attempt leaves the window.
- **Unknown users:** same 401/429 body and header; a dummy BCrypt hash (random per process) is checked so the unknown path costs the same. Unknown names are throttled exactly like real ones.
- **Client IP is `getRemoteAddr()`**, never `X-Forwarded-For` (client-controlled, would let an attacker dodge every limit). Behind a proxy this must be set up deliberately.
- **IP cap is an MVC interceptor, not a filter,** so the 429 goes through `GlobalExceptionHandler` and has the standard ProblemDetail shape. It counts in a fixed one-minute window via `INSERT ... ON DUPLICATE KEY UPDATE` and returns (does not throw) from the transaction so the increment commits. Fixed windows allow up to 2x the cap across a window boundary.
- **Refresh token = 256 random bits, SHA-256 hashed:** a fast hash is correct for high-entropy tokens (nothing to brute-force); BCrypt would only add latency.
- **Rotation under `SELECT ... FOR UPDATE`:** one winner; the losers then see a revoked row and take the reuse path. Consequence: 8 racing refreshes of one token end with *the whole family revoked* (the winner's new token too). That is what the specified rule implies; a legitimate client that refreshes twice in parallel is logged out. A grace window would soften it but weakens theft detection.
- **Reuse result is returned, not thrown,** from `RefreshTokenTx` so the family revoke commits. One identical 401 for unknown / expired / revoked / reused.
- **Logout revokes the whole family** of the presented token (an old token still ends the session), always 204. This is slightly broader than "revoke the presented token"; for the current leaf token the two are identical.
- **`replaced_by_id` is `ON DELETE SET NULL`** so the cleanup job can delete a chain in any order. Expired tokens are kept for `cleanup-retention-seconds` (1 day) so a replay of a just-expired token still trips reuse detection.
- **Cleanup job** (`AuthCleanupScheduler`) is off by default, like `PayrollScheduler`; enable with `app.auth.cleanup.enabled=true`.
- **`java.time.Clock` bean** injected into the throttle, the IP limiter, refresh tokens and cleanup. `JwtService` still uses `Instant.now()` (not touched: out of scope, and jjwt validates expiry with the real clock anyway).
- **Test profiles raise the IP cap to 100000:** the whole suite shares MockMvc's `127.0.0.1`, and the production cap of 30/min tripped an existing test. `AuthIpRateLimitTest` sets the real 30.
- **`LoginRequest` is now bounded** (email <= 255, password <= 100) so a client cannot push huge strings into the attempts table or BCrypt.
- **Verified for real (2026-12-06, Docker Desktop, mysql:8.4):** `RefreshTokenConcurrencyMySqlTest` 5/5 repetitions: exactly 1x 200 and 7x 401, family of 2 rows, both revoked, `replaced_by_id` linked. **Negative control:** with the row lock removed (plain `findByTokenHash`), the same test failed 5/5 with 4, 3, 3, 2 and 2 successful refreshes. `LoginLockoutConcurrencyMySqlTest` 5/5: never more than 5 password checks.
- **Not proven / not built:**
  - **Single instance only.** Nothing was run with two app instances; the DB-level locks should make rotation safe across instances, but only one JVM was tested. The IP counter and lockout are DB-backed, so they would be shared, but this is untested.
  - **No distributed or high-rate rate limiting:** every `/api/auth/**` request is one DB write, and the hot row for a busy IP is a lock point. Not load-tested.
  - **No device/session management:** no list of sessions, no "log out everywhere", no per-device naming, no absolute session lifetime (a family slides forever while used), no revoke-on-password-change (there is no password-change endpoint).
  - **Access tokens are not revocable;** they live up to 15 minutes after logout.
  - **Deadlocks:** a successful login's `clear` (range delete) racing failed attempts for the same email+IP, or reuse-detection racing a legitimate rotation of a sibling token in the same family, could deadlock; MySQL would abort one and the API returns 409 (retryable). Not reproduced, not tested.
  - **Timing equality is a coarse check** (unknown-user median >= half the wrong-password median over 7 samples each), not a statistical proof.
  - **Proxy deployments:** `forward-headers-strategy` behaviour was not tested.
  - CI for this branch was not run (nothing pushed); the OpenAPI annotations were compiled but I did not open Swagger UI.
