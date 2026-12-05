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

Still not verified: Docker Compose container run; free-tier Render/production deploy; partner rates via Maven `-Dspring-boot.run.jvmArguments` with multiple `-D` (space-split); use env vars `PARTNER_SIMULATED_*` instead.
