# Cursor Prompts: Salary Advance Service

Two ways to run this. Pick one.

- **Staged (recommended):** paste Stage 0, then 1, 2 and so on, one new Cursor chat each. Each stage ends with a study note and a 15-minute explain-back. You can answer project questions because you read each piece while it was still small.
- **One-shot (your preference):** paste the One-Shot Prompt at the bottom once. Cursor still writes a study note per stage, so you can read them in order afterwards. Trade-off: you meet 40-plus files at once, and a mid-run mistake compounds.

## Before you start

1. Finish SETUP.md first (JDK 21, MySQL, Cursor, Git).
2. Create an empty folder `salary-advance`, copy `SPEC.md` into it, open the folder in Cursor.
3. Use Agent mode. Attach `@SPEC.md` to every prompt. Start a new chat for each stage.
4. Run `git init` and commit after every stage. If a stage goes wrong, `git reset --hard` and re-run it.

## Explain-back (after every stage)

Open `docs/study/stage-N.md`. Close it. Tell Claude, in your own words: what was built, how one request flows through it, and the three interview questions at the bottom. Claude will mark you like an interviewer and tell you what to re-read.

---

## Stage 0: Bootstrap and conventions

```
Read @SPEC.md fully. This is Stage 0 of 6. Do only this stage.

Goal: an empty but running Spring Boot project plus a conventions file.

Do:
1. Generate a Maven project (Java 21, Spring Boot 3.5.x, packaging jar, group com.example, artifact salary-advance, package com.example.salaryadvance) with these dependencies: web, data-jpa, security, validation, actuator, mysql driver, flyway-core, flyway-mysql, h2 (test scope), and test starters including spring-security-test. Try the Spring Initializr API at https://start.spring.io with the newest 3.5.x it offers. If Initializr does not offer 3.5, write the pom by hand using spring-boot-starter-parent with the newest 3.5.x version you can confirm exists, and add the Maven Wrapper.
2. Add io.jsonwebtoken jjwt-api, jjwt-impl (runtime), jjwt-jackson (runtime), version 0.12.x.
3. Create AGENTS.md in the repo root summarizing SPEC.md section 2 (stack) and section 14 (conventions) in under 40 lines so future prompts follow them.
4. Create application.yml, application-dev.yml, application-test.yml per SPEC section 10. Read DB and secrets from environment variables. Create .env.example and .gitignore (include .env, target/, .idea/, .vscode/).
5. Create the empty package folders from SPEC section 11 with a package-info.java only where useful. Do not add feature code.
6. Create docs/study/ and write docs/study/stage-0.md.

Constraints: no Lombok, no feature code, do not invent dependencies beyond SPEC section 2.

Verify: run ./mvnw -q clean compile. Then start the app with the dev profile against MySQL if DB_URL is set; otherwise just confirm it compiles. Report the exact versions resolved (Spring Boot, Java, jjwt).

Checklist to report at the end (mark each done or not done):
- [ ] pom resolves; ./mvnw clean compile passes
- [ ] AGENTS.md exists and is under 40 lines
- [ ] three application*.yml files exist; no secrets in them
- [ ] .env.example and .gitignore exist
- [ ] docs/study/stage-0.md exists

Study note (docs/study/stage-0.md): what each dependency is for (one line each), what a Spring Boot starter is, what @SpringBootApplication combines, why ddl-auto is validate, why profiles exist. End with three interview questions and short model answers. Then STOP. Do not start Stage 1.
```

## Stage 1: Schema, entities, repositories

```
Read @SPEC.md and @AGENTS.md. This is Stage 1 of 6. Do only this stage.

Goal: the database layer.

Do:
1. Create src/main/resources/db/migration/V1__init.sql exactly as in SPEC section 3.1.
2. Create the entities User, Employee, AdvanceRequest, AdvanceStatusHistory and the AdvanceStatus and Role enums (SPEC 3.2). Lazy ManyToOne, EnumType.STRING, @Version on AdvanceRequest, BigDecimal money, Instant for timestamps. No Lombok.
3. Create Spring Data repositories: UserRepository (findByEmail, existsByEmail), EmployeeRepository (findByUserId, a method that loads by id with PESSIMISTIC_WRITE lock, filtered search for admin listing), AdvanceRequestRepository (find by employee and idempotency key, sum of amount for an employee in statuses REQUESTED/APPROVED/DISBURSED, paged queries for employee and admin), AdvanceStatusHistoryRepository.
4. Write @DataJpaTest tests with H2 in MySQL mode (test profile; Flyway off, create-drop) for: the outstanding-sum query, the unique (employee, key) constraint, and the pessimistic-lock method compiling and returning a row.
5. Write docs/study/stage-1.md.

Constraints: ddl-auto stays validate in dev. Do not write services or controllers.

Verify: ./mvnw -q test. If MySQL is reachable, also run the app with the dev profile and confirm Flyway applied V1 and Hibernate validation passes. Include the Flyway log line in your report.

Checklist:
- [ ] V1__init.sql matches SPEC 3.1
- [ ] four entities, two enums, four repositories
- [ ] repository tests pass
- [ ] app starts against MySQL with Flyway V1 applied (or state clearly that MySQL was not reachable)
- [ ] docs/study/stage-1.md exists

Study note: why Flyway, why validate, what LAZY means and when LazyInitializationException appears, what the unique constraint protects, what each index serves, why BigDecimal. End with three interview questions and model answers. Then STOP.
```

## Stage 2: Common errors and security

```
Read @SPEC.md and @AGENTS.md. This is Stage 2 of 6. Do only this stage.

Goal: error handling foundation, then authentication and authorization.

Do:
1. common/: PageResponse record, the four custom exceptions from SPEC section 7, and GlobalExceptionHandler (@RestControllerAdvice) returning ProblemDetail for every case listed in SPEC 7.
2. security/: JwtService (issue, parse, validate; HS256; 15 minute expiry; secret from JWT_SECRET; fail fast if shorter than 32 bytes outside the test profile), JwtAuthFilter (OncePerRequestFilter), UserPrincipal, custom AuthenticationEntryPoint (401 ProblemDetail), custom AccessDeniedHandler (403 ProblemDetail).
3. config/: SecurityConfig with stateless sessions, CSRF disabled with a one-line comment why, BCryptPasswordEncoder bean, /api/auth/** and /actuator/health public, /api/admin/** requires ADMIN, everything else authenticated, method security enabled.
4. auth/: AuthController and AuthService for POST /api/auth/register and POST /api/auth/login per SPEC section 5. Register creates a user with role EMPLOYEE and rejects duplicate email with 409. Login returns the same 401 for unknown email and wrong password.
5. Dev-profile CommandLineRunner that seeds an admin from ADMIN_EMAIL and ADMIN_PASSWORD if none exists.
6. Tests: JwtService unit tests (valid, expired, tampered), MockMvc tests for register/login happy paths, duplicate email, wrong password, and 401 without a token on a protected path.
7. Write docs/study/stage-2.md.

Verify: ./mvnw -q test. Then, if MySQL is reachable, start the app and curl register and login; show the responses.

Checklist:
- [ ] register 201, duplicate 409, login 200 with token, bad login 401
- [ ] protected route without token returns 401 ProblemDetail
- [ ] app fails to start with a short JWT_SECRET (outside test)
- [ ] passwords are BCrypt hashed; nothing sensitive is logged
- [ ] tests pass; docs/study/stage-2.md exists

Study note: the JWT flow step by step (what is in the token, what the filter does, where the Authentication goes), 401 vs 403, why stateless means CSRF can be off, why BCrypt not SHA-256, what ProblemDetail is. End with three interview questions and model answers. Then STOP.
```

## Stage 3: Employees and advances (the core)

```
Read @SPEC.md and @AGENTS.md. This is Stage 3 of 6. Do only this stage.

Goal: the business logic. This is the most important stage; follow SPEC sections 4 and 5 exactly.

Do:
1. employee/: DTO records, EmployeeService, controllers for GET /api/employees/me, POST/GET/PATCH under /api/admin/employees with pagination and filters per SPEC 8.
2. advance/: AdvanceService with
   - create(employeeId, Idempotency-Key, request): one @Transactional method that locks the employee row with PESSIMISTIC_WRITE, applies the idempotency rules of SPEC 4.1 (replay, mismatch, race recovery on unique constraint violation), applies the 40 percent limit and amount bounds, inserts the request and the first history row.
   - transition(advanceId, newStatus, adminUserId): enforces the state machine of SPEC section 4 in a dedicated AdvanceStateMachine class (a Map of allowed transitions, not nested ifs), writes a history row, relies on @Version, maps optimistic lock failure to 409.
   - queries honoring visibility rule 7.
   - AdvanceController: POST /api/advances (201 with Location, or 200 with Idempotent-Replay: true), GET /api/advances, GET /api/advances/{id} with history, and AdminAdvanceController PATCH /api/admin/advances/{id}/status.
3. Unit tests with Mockito for: limit calculation, every legal and illegal transition, replay vs mismatch. MockMvc tests for 201 then 200 replay, 422 on limit, 409 on illegal transition, 404 on another employee's advance, 403 for employee on an admin path.
4. One concurrency test: two threads submit requests whose total exceeds the limit; exactly one succeeds.
5. Write docs/study/stage-3.md.

Verify: ./mvnw -q test. If MySQL is reachable, run the app and walk the full flow with curl: register, admin creates employee profile, request advance, repeat with the same key, approve, disburse, repay. Show the responses.

Checklist:
- [ ] limit rule works; 422 detail states the headroom
- [ ] replay returns the original with Idempotent-Replay: true; same key with different amount returns 422
- [ ] illegal transition returns 409 ProblemDetail
- [ ] every transition writes a history row in the same transaction
- [ ] concurrency test passes
- [ ] employee cannot see another employee's advance (404)
- [ ] docs/study/stage-3.md exists

Study note: walk one POST /api/advances request through every class in order; explain the pessimistic lock and why the check and insert must share a transaction; idempotency in plain words; optimistic vs pessimistic locking; why a Map-based state machine. End with five interview questions and model answers. Then STOP.
```

## Stage 4: Report, requests file, README

```
Read @SPEC.md and @AGENTS.md. This is Stage 4 of 6. Do only this stage.

Do:
1. report/: ReportController and ReportService for GET /api/admin/reports/summary?minRequests=2 per SPEC section 9, using JPQL constructor expressions or a native query. One comment above each query naming its SQL concept (JOIN, GROUP BY, HAVING).
2. A repository test for the aggregation with seeded rows.
3. requests.http at the repo root covering every endpoint in order, using variables for the base URL and tokens, for the VS Code REST Client extension.
4. README.md: what the project is, stack, prerequisites, setup, run, test, endpoint table, and a short architecture section (package layout and request flow).
5. Write docs/study/stage-4.md.

Verify: ./mvnw -q test; run the app and execute the report request; show the response.

Checklist:
- [ ] report returns per-employer aggregates and frequentRequesters
- [ ] requests.http works top to bottom
- [ ] README lets a stranger run the project
- [ ] docs/study/stage-4.md exists

Study note: write the report SQL in plain MySQL, then explain WHERE vs HAVING with this example, what a constructor expression is, JPQL vs native. End with three interview questions and model answers. Then STOP.
```

## Stage 5: Test hardening

```
Read @SPEC.md section 12 and @AGENTS.md. This is Stage 5 of 6. Do only this stage.

Do:
1. Audit existing tests against SPEC section 12. List what is covered and what is missing.
2. Add the missing tests. Use @MockitoBean, never @MockBean. Add edge cases: amount 99.99, 100.00, 100.001, negative, null; Idempotency-Key empty, 65 characters, missing; expired and tampered JWT on a real endpoint; inactive employee requesting; PATCH with an unknown field.
3. Run ./mvnw clean verify and report test count and any flaky tests. Fix flakiness; do not disable tests.
4. Write docs/study/stage-5.md.

Checklist:
- [ ] every bullet in SPEC section 12 has a test
- [ ] edge cases above covered
- [ ] ./mvnw clean verify passes twice in a row
- [ ] docs/study/stage-5.md exists

Study note: what each test type proves, unit vs slice vs full-context tests, what Mockito is doing, why the concurrency test is hard to make reliable. End with three interview questions and model answers. Then STOP.
```

## Stage 6: Docker (optional, cut first if behind)

```
Read @SPEC.md section 13 and @AGENTS.md. This is Stage 6 of 6. Do only this stage.

Do:
1. Multi-stage Dockerfile: Maven build stage, slim JRE 21 runtime stage, non-root user, no secrets baked in.
2. docker-compose.yml: mysql:8 with named volume and healthcheck; app depends on healthy MySQL; configuration from .env.
3. Update README with the compose commands.
4. Write docs/study/stage-6.md.

Verify: docker compose config (syntax), and docker compose up --build if Docker is running; show the health endpoint response.

Checklist:
- [ ] image builds; container runs as non-root
- [ ] compose brings up app and MySQL; /actuator/health returns UP
- [ ] no secrets in the image or repo
- [ ] docs/study/stage-6.md exists

Study note: image vs container, multi-stage builds and why, what depends_on with a healthcheck solves, why not run as root. End with three interview questions and model answers. Then STOP.
```

---

## One-Shot Prompt

```
Read @SPEC.md fully. Build the entire project in order: Stage 0 to Stage 6 as defined in @CURSOR_PROMPTS.md. Work autonomously and do not ask me questions; make decisions per SPEC.md and record any decision not covered by it in docs/decisions.md with one line of reasoning.

For each stage: implement it, run its verification, fix failures before continuing, git commit with message "stage N: <title>", and write docs/study/stage-N.md following that stage's study-note instructions (include model answers to its interview questions).

If MySQL is not reachable, finish everything that does not need it, and list in docs/decisions.md exactly what was not verified against MySQL.

At the end print: the final Definition of Done checklist from SPEC section 15 with each item marked done or not done and a one-line evidence note, the total test count, and the list of study notes in reading order.
```

## Fixing common Cursor drift

If Cursor does any of these, paste the matching correction:

- Used Lombok or field injection: `Follow @AGENTS.md: no Lombok, constructor injection only. Rewrite the files you touched.`
- Returned an entity from a controller: `Entities must not leave the service layer. Add DTO records and map.`
- Used @MockBean: `Use @MockitoBean; @MockBean is deprecated in Spring Boot 3.4+.`
- Added features not in SPEC (Kafka, Redis, refresh tokens): `Remove it. It is out of scope per SPEC section 1.`
- Let Hibernate create tables: `ddl-auto must be validate; schema comes only from Flyway.`
