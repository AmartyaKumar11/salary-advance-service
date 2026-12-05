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

Still not verified: free-tier Render/production deploy; partner rates via Maven `-Dspring-boot.run.jvmArguments` with multiple `-D` (space-split); use env vars `PARTNER_SIMULATED_*` instead.
