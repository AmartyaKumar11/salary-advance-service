# Decisions (not covered by SPEC.md)

- Spring Boot **3.5.16**: Initializr no longer offers 3.5.x; hand-wrote pom against newest 3.5 patch on Maven Central.
- jjwt **0.12.6**: newest 0.12.x release (SPEC pins 0.12.x, not 0.13).
- `spring.config.import: optional:file:.env[.properties]` in `application-dev.yml` so a plain KEY=value `.env` loads without exporting vars in the shell.

- Entity @Table(uniqueConstraints=...) on AdvanceRequest so H2 create-drop enforces the same unique key as Flyway for repository tests.
- equest_fingerprint uses columnDefinition=CHAR(64) so Hibernate validate matches Flyway CHAR (not VARCHAR).

- ConflictException maps duplicate email to 409 (SPEC auth rule; not listed in section 7 exception set).
- Exclude UserDetailsServiceAutoConfiguration; auth is JWT-only, no in-memory default user.
- Force Jwts.SIG.HS256 so long secrets do not silently upgrade to HS512.

- AdvanceCreateTx separate bean so @Transactional apply on create (avoid self-invocation).
- AdvanceIdempotencyLookup uses REQUIRES_NEW for unique-constraint race recovery reads.

- spring.jackson.deserialization.fail-on-unknown-properties=true so PATCH with unknown fields returns 400.

- Docker Compose config validated (docker compose config); container run not verified because Docker Desktop engine was not running.

- Payroll column named payroll_month (not month) because H2 treats month as reserved in MySQL mode.
