# AGENTS.md — Salary Advance Service

Follow SPEC.md. This file is a short reminder of non-negotiables.

## Stack (SPEC §2)

- Java 21, Spring Boot 3.5.x, Maven Wrapper
- MySQL 8 + Flyway; JPA with `ddl-auto: validate`
- JWT HS256 via jjwt 0.12.x, BCrypt, ProblemDetail errors
- Tests: JUnit 5, Mockito, MockMvc, `@DataJpaTest` + H2 (MySQL mode)
- Real-DB tests: Testcontainers MySQL 8.4, `@Tag("mysql")`, extend `AbstractMySqlIntegrationTest`; excluded from the default build, run with `-Pmysql-tests` / `-Pall-tests`
- Base package: `com.example.salaryadvance`

## Conventions (SPEC §14)

1. Constructor injection only. No field `@Autowired`.
2. No Lombok. DTOs are records. Entities have explicit getters/setters.
3. Controllers: no business logic, never touch repositories.
4. `@Transactional` on services; reads use `readOnly = true`.
5. No entity in an API response — map to DTO records.
6. Short comments only for non-obvious reasons (lock, idempotency, fingerprint, state machine).
7. Fail fast: validate at the boundary; throw typed exceptions inside.
8. Keep classes small (~200 lines); split if larger.
9. Use `@MockitoBean`, never `@MockBean`.
10. Out of scope: payments, frontend, Kafka, microservices, multi-tenancy, email/SMS, cache, OAuth social. (Refresh tokens moved in scope in Phase 3, owner request.)

## Observability (Phase 2)

- Every request carries `X-Request-Id` / MDC `requestId` (`observability.CorrelationIdFilter`); never log a client value that bypasses its validation.
- Metrics only through the opt-in `metrics` profile on the separate management port. Never expose `/actuator/prometheus` on the application port; increment business counters only after the transaction commits.

Any decision not in SPEC.md goes in `docs/decisions.md` with one line of reasoning.
