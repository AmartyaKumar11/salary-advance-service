# Salary Advance Service: Project Spec

Put this file in the repository root. Every Cursor prompt refers to it by section number.

## 1. Purpose and scope

A backend REST API where employees request an advance on their salary and admins approve, disburse and close it. It is a learning and portfolio project for a Java/Spring Boot backend internship interview. It mirrors the kind of problem a salary-linked fintech solves: money-adjacent state changes that must be correct under retries and concurrency.

In scope: authentication, employees, advance requests with a state machine, idempotent creation, concurrency safety, validation, pagination, one reporting endpoint, tests, Docker.

Out of scope (do not build): real payments, a frontend, Kafka or any message broker, microservices, multi-tenancy, email or SMS, caching, OAuth2 social login. (Refresh tokens and login rate limiting were added in Phase 3 at the owner's request.)

## 2. Pinned stack decisions

| Area | Decision | Reason |
|---|---|---|
| Language | Java 21 (LTS) | Current LTS the interview material assumes |
| Framework | Spring Boot 3.5.x (latest 3.5 patch) | Matches tutorials and most interview material. 3.5 is end-of-life since 2026-06-30; see SETUP.md for the 4.1 switch |
| Build | Maven with the Maven Wrapper (`mvnw`) | No separate Maven install needed |
| Database | MySQL 8.0+ | Already used for SQL practice; JD mentions SQL/MySQL-style databases |
| Migrations | Flyway (`flyway-core`, `flyway-mysql`) | Schema is versioned SQL, not auto-generated |
| Persistence | Spring Data JPA (Hibernate), `ddl-auto: validate` | Hibernate validates against Flyway, never creates tables |
| Security | Spring Security, stateless JWT (HS256) via `jjwt` 0.12.x, BCrypt | Standard interview topic |
| Validation | Jakarta Bean Validation (`spring-boot-starter-validation`) | |
| Errors | RFC 7807 `ProblemDetail` | Built into Spring 6+ |
| Monitoring | Actuator, only `health` and `info` exposed | |
| Tests | JUnit 5, Mockito, MockMvc, `@DataJpaTest` with H2 (MySQL mode) | |
| Packaging | Multi-stage Dockerfile and `docker-compose.yml` (app + MySQL) | Stage 6, optional |
| Style | No Lombok. DTOs are Java records. Constructor injection only | Every line is visible and explainable |

Base package: `com.example.salaryadvance`. Rename if you wish, but keep one consistent root.

## 3. Domain model and schema

Money is always `BigDecimal` in Java and `DECIMAL(12,2)` in MySQL. Never `double` or `float`.

### 3.1 Flyway migration `V1__init.sql`

```sql
CREATE TABLE users (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  email         VARCHAR(255) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role          ENUM('EMPLOYEE','ADMIN') NOT NULL,
  created_at    DATETIME(6) NOT NULL,
  CONSTRAINT uq_users_email UNIQUE (email)
);

CREATE TABLE employees (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id        BIGINT NOT NULL,
  employer_name  VARCHAR(120) NOT NULL,
  employee_code  VARCHAR(40)  NOT NULL,
  full_name      VARCHAR(120) NOT NULL,
  monthly_salary DECIMAL(12,2) NOT NULL,
  active         BOOLEAN NOT NULL DEFAULT TRUE,
  created_at     DATETIME(6) NOT NULL,
  CONSTRAINT uq_employees_user UNIQUE (user_id),
  CONSTRAINT uq_employees_employer_code UNIQUE (employer_name, employee_code),
  CONSTRAINT fk_employees_user FOREIGN KEY (user_id) REFERENCES users(id),
  CONSTRAINT ck_employees_salary CHECK (monthly_salary > 0)
);

CREATE TABLE advance_requests (
  id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
  employee_id         BIGINT NOT NULL,
  amount              DECIMAL(12,2) NOT NULL,
  status              ENUM('REQUESTED','APPROVED','REJECTED','DISBURSED','REPAID') NOT NULL,
  reason              VARCHAR(255) NULL,
  idempotency_key     VARCHAR(64) NOT NULL,
  request_fingerprint CHAR(64) NOT NULL,
  version             BIGINT NOT NULL DEFAULT 0,
  requested_at        DATETIME(6) NOT NULL,
  updated_at          DATETIME(6) NOT NULL,
  CONSTRAINT uq_advance_employee_key UNIQUE (employee_id, idempotency_key),
  CONSTRAINT fk_advance_employee FOREIGN KEY (employee_id) REFERENCES employees(id),
  CONSTRAINT ck_advance_amount CHECK (amount > 0),
  INDEX idx_advance_employee_status (employee_id, status),
  INDEX idx_advance_status_requested (status, requested_at)
);

CREATE TABLE advance_status_history (
  id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
  advance_id         BIGINT NOT NULL,
  from_status        ENUM('REQUESTED','APPROVED','REJECTED','DISBURSED','REPAID') NULL,
  to_status          ENUM('REQUESTED','APPROVED','REJECTED','DISBURSED','REPAID') NOT NULL,
  changed_by_user_id BIGINT NOT NULL,
  changed_at         DATETIME(6) NOT NULL,
  CONSTRAINT fk_hist_advance FOREIGN KEY (advance_id) REFERENCES advance_requests(id),
  CONSTRAINT fk_hist_user FOREIGN KEY (changed_by_user_id) REFERENCES users(id),
  INDEX idx_hist_advance (advance_id)
);
```

### 3.2 Entities

`User`, `Employee`, `AdvanceRequest`, `AdvanceStatusHistory`, mapped one-to-one with the tables above. `AdvanceRequest` has a `@Version` field. Associations are `@ManyToOne(fetch = LAZY)`. Enums are stored with `@Enumerated(EnumType.STRING)`. Entities are never returned from controllers; map to DTO records.

## 4. Business rules

1. **Outstanding amount** for an employee = sum of `amount` for their advances in status `REQUESTED`, `APPROVED`, `DISBURSEMENT_PENDING` or `DISBURSED`.
2. **Limit**: outstanding plus the new amount must not exceed 40% of `monthly_salary`. Otherwise respond 422 with the limit and the headroom in `detail`.
3. **Amount bounds**: minimum 100.00, scale at most 2 decimal places.
4. Only `active` employees can request an advance (otherwise 403).
5. **State machine** (anything else is 409):
   - `REQUESTED` → `APPROVED` or `REJECTED` (admin)
   - `APPROVED` → `DISBURSEMENT_PENDING` (admin; starts partner disbursement)
   - `DISBURSEMENT_PENDING` → `DISBURSED` or `DISBURSEMENT_FAILED` (partner outcome only)
   - `DISBURSEMENT_FAILED` → `DISBURSEMENT_PENDING` (admin retry, max 3 attempts)
   - `DISBURSED` → `REPAID` (admin or payroll)
   - `REJECTED` and `REPAID` are terminal.
6. Every transition, including the initial creation (from_status NULL), writes an `advance_status_history` row in the same transaction.
7. **Visibility**: an employee sees only their own advances; an admin sees all. An employee requesting someone else's advance id gets 404, not 403 (do not leak existence).

### 4.1 Idempotency (POST /api/advances)

- Header `Idempotency-Key` is required, 1 to 64 characters. Missing or invalid is 400.
- `request_fingerprint` = SHA-256 hex of `employeeId|amount (scaled to 2 dp)|reason (trimmed, empty if null)`.
- Same employee, same key, same fingerprint: return the originally created resource with HTTP 200 and header `Idempotent-Replay: true`. Do not create anything.
- Same employee, same key, different fingerprint: 422 with detail explaining the key was used with a different request.
- First creation returns 201 with a `Location` header.
- If two requests with the same new key race, the unique constraint `uq_advance_employee_key` rejects the loser. Catch `DataIntegrityViolationException`, re-read by (employee, key) in a new transaction, and return the replay response.

### 4.2 Concurrency

- Creating an advance runs in one `@Transactional` method that first loads the `Employee` row with `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`), then computes outstanding, checks the limit, and inserts. Two simultaneous requests for the same employee are serialized, so the limit cannot be overdrawn.
- Status transitions rely on `@Version`. An `ObjectOptimisticLockingFailureException` maps to 409 with a retry hint.

## 5. API

Base path `/api`. JSON only. All endpoints except the first two require `Authorization: Bearer <jwt>`.

| Method | Path | Role | Notes | Success |
|---|---|---|---|---|
| POST | `/auth/register` | public | Creates a `USER` with role `EMPLOYEE`. Body: email, password (min 8). Does not create an employee profile | 201 |
| POST | `/auth/login` | public | Body: email, password. Returns `{accessToken, tokenType, expiresInSeconds}` | 200 |
| GET | `/employees/me` | EMPLOYEE | Own employee profile | 200 |
| POST | `/admin/employees` | ADMIN | Creates an employee profile for an existing user: userId, employerId, employeeCode, fullName, monthlySalary | 201 |
| GET | `/admin/employees` | ADMIN | Paginated; filters `employerId`, `active` | 200 |
| PATCH | `/admin/employees/{id}` | ADMIN | Partial update: monthlySalary, active, fullName | 200 |
| POST | `/advances` | EMPLOYEE | Section 4.1. Body: amount, reason | 201 or 200 |
| GET | `/advances` | EMPLOYEE, ADMIN | Employee: own. Admin: all, filter `status`, `employeeId`. Paginated | 200 |
| GET | `/advances/{id}` | EMPLOYEE, ADMIN | Visibility rule 7. Includes status history | 200 |
| PATCH | `/admin/advances/{id}/status` | ADMIN | Body: `{"status": "APPROVED"}`. State machine in section 4 | 200 |
| GET | `/admin/reports/summary` | ADMIN | Section 9 | 200 |
| GET | `/actuator/health` | public | | 200 |

HTTP semantics to respect: 400 malformed or failed validation, 401 unauthenticated, 403 authenticated but forbidden, 404 not found, 409 state conflict, 422 business rule violation.

## 6. Security

- Stateless: `SessionCreationPolicy.STATELESS`, CSRF disabled (documented reason: token API with no cookies).
- Passwords hashed with `BCryptPasswordEncoder`. Never log passwords or tokens.
- JWT HS256. Claims: `sub` = user id, `role`, `iat`, `exp` (15 minutes). Secret from env `JWT_SECRET` (at least 32 bytes); the app refuses to start if it is missing or too short outside the `test` profile.
- A `OncePerRequestFilter` reads the bearer token, validates it, and sets the `Authentication`. Invalid or expired token yields 401 as ProblemDetail through a custom `AuthenticationEntryPoint`; role failures yield 403 through an `AccessDeniedHandler`.
- Method security (`@EnableMethodSecurity`) plus URL rules: `/api/admin/**` requires `ADMIN`.
- Login failure always returns the same 401 message for unknown email and wrong password.
- A dev-profile `CommandLineRunner` seeds one admin from `ADMIN_EMAIL` and `ADMIN_PASSWORD` env vars if no admin exists. Never in `prod`.

## 7. Error format

One `@RestControllerAdvice`. Every error is `application/problem+json` with `type`, `title`, `status`, `detail`, `instance`. Validation errors add an `errors` object mapping field to message. Cover: `MethodArgumentNotValidException`, `ConstraintViolationException`, missing header, `HttpMessageNotReadableException`, not found, state conflict, business rule violation, optimistic lock, `DataIntegrityViolationException`, access denied, and a generic fallback that returns a safe message and logs the stack trace server side. Custom exceptions: `ResourceNotFoundException`, `InvalidStateTransitionException`, `BusinessRuleViolationException`, `IdempotencyKeyReuseException`.

## 8. Pagination

Query params `page` (0-based, default 0), `size` (default 20, max 100), `sort` (whitelisted fields only; unknown field is 400). Response wrapper record: `content`, `page`, `size`, `totalElements`, `totalPages`.

## 9. Report endpoint

`GET /api/admin/reports/summary?minRequests=2`

Returns per employer id (and name): total requests, total amount, and a count per status. Also returns `frequentRequesters`: employees with at least `minRequests` requests in the last 30 days (`GROUP BY employee_id HAVING COUNT(*) >= :minRequests`). Implement the aggregation with JPQL constructor expressions or a native query. Add a one-line comment above each query naming the SQL concept it exercises (GROUP BY, HAVING, JOIN).

## 10. Configuration and profiles

- `application.yml`: common settings, `spring.jpa.hibernate.ddl-auto: validate`, `spring.jpa.open-in-view: false`, Flyway enabled, actuator exposure limited to `health,info`.
- `application-dev.yml`: MySQL URL from env, SQL logging on, admin seeding on, and `spring.config.import: optional:file:.env[.properties]` so a local plain `KEY=value` `.env` file is read (Spring Boot does not load `.env` by itself).
- `application-test.yml`: H2 in MySQL mode, Flyway disabled, `ddl-auto: create-drop`, fixed test JWT secret.
- No secrets in the repo. Provide `.env.example` listing `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`. Add `.env` to `.gitignore`.

## 11. Package layout

```
com.example.salaryadvance
  SalaryAdvanceApplication
  config/        security config, jackson/time config, properties
  security/      JwtService, JwtAuthFilter, handlers, UserPrincipal
  auth/          AuthController, AuthService, dto
  employee/      Employee, EmployeeRepository, EmployeeService, controllers, dto
  employer/      Employer entity, admin CRUD
  payroll/       Payroll runs, scheduler, system actor
  advance/       AdvanceRequest, AdvanceStatus, repositories, AdvanceService, controllers, dto, history
  partner/       PartnerClient, simulated client, disbursement attempts
  report/        ReportController, ReportService, dto
  common/        PageResponse, exceptions, GlobalExceptionHandler
```

Package by feature, so a reader can open one folder and see one concept end to end.

## 12. Tests (minimum)

- Unit (Mockito): `AdvanceService` limit calculation, every legal and illegal state transition, idempotent replay vs reuse with a different payload, `JwtService` issue/validate/expired.
- Repository (`@DataJpaTest`): outstanding-sum query, report aggregation query, unique constraint on (employee, key).
- Web (`@WebMvcTest` or `@SpringBootTest` + MockMvc, `@MockitoBean` not `@MockBean`): 401 without token, 403 employee on admin path, 400 on validation, 201 then 200 replay on the same key, 409 on illegal transition, 404 on another employee's advance.
- One concurrency test: two threads submitting requests whose sum exceeds the limit; exactly one succeeds. May use `@SpringBootTest` against H2 if MySQL locking cannot be reproduced; state the limitation in a comment.

## 13. Docker and run

- Multi-stage `Dockerfile`: Maven build stage, then a slim JRE 21 runtime stage running as a non-root user.
- `docker-compose.yml`: `mysql:8` with a named volume and a healthcheck, `app` depends on healthy MySQL, env from `.env`.
- Commands documented in the README: run locally (`./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`), run tests (`./mvnw test`), run with compose.
- Provide `requests.http` with every endpoint in order (register, login, create employee, request advance, replay, approve, disburse, repay, report) for the VS Code REST Client extension.

## 14. Code conventions (for Cursor)

1. Constructor injection only. No field `@Autowired`.
2. No Lombok. DTOs are records. Entities have explicit getters and the setters they need.
3. Controllers contain no business logic and never touch repositories.
4. `@Transactional` on service methods; read-only methods use `readOnly = true`.
5. No entity leaves the service layer in an API response.
6. Short comments only where the reason is non-obvious (locking, idempotency, fingerprint, state machine).
7. Fail fast: validate inputs at the boundary, throw typed exceptions inside.
8. Small classes. If a class exceeds roughly 200 lines, split it.

## 15. Definition of done

- [ ] `./mvnw clean verify` passes from a clean clone
- [ ] App starts against MySQL with the dev profile; Flyway applies V1 and Hibernate validates
- [ ] Every endpoint in section 5 works via `requests.http`
- [ ] Idempotent replay returns 200 and `Idempotent-Replay: true`; different payload with same key returns 422
- [ ] Limit rule enforced; concurrency test passes
- [ ] Illegal state transition returns 409 ProblemDetail
- [ ] Employee cannot read another employee's advance (404)
- [ ] Report endpoint returns aggregates and `frequentRequesters`
- [ ] No secrets committed; `.env.example` present
- [ ] README has setup, run, test and endpoint list
- [ ] `docs/study/` has one note per stage (see CURSOR_PROMPTS.md)
- [ ] (Optional) `docker compose up` brings up the app and MySQL
- [ ] Employer CRUD and payroll run (including idempotent second month run) work
- [ ] Report groups by employer id
- [ ] Disbursement goes APPROVED → PENDING → DISBURSED/FAILED via partner; partner call is outside the DB transaction
- [ ] TIMEOUT can be reconciled; max 3 attempts returns 409

## 16. Interview defense map

| Feature | Questions it lets you answer |
|---|---|
| Layered package-by-feature structure | How did you structure the app? Why keep controllers thin? |
| Constructor injection | What is dependency injection? Constructor vs field injection? |
| Flyway plus `ddl-auto: validate` | Why not let Hibernate create tables? |
| Schema, unique constraints, indexes | Why these keys and indexes? What does the composite index serve? |
| `BigDecimal` / `DECIMAL(12,2)` | Why not double for money? |
| JWT filter, BCrypt, roles | How does JWT auth work step by step? 401 vs 403? |
| Idempotency key | What happens if the same request arrives twice? |
| Pessimistic lock plus `@Version` | How do you handle concurrent updates on one row? Optimistic vs pessimistic? |
| State machine and history table | How do you model workflow states and auditing? |
| `@Transactional` | What does it do? Why must the lock and the insert share a transaction? |
| ProblemDetail advice | How do you handle exceptions globally? |
| Pagination | How do you design pagination and sorting safely? |
| Report query | GROUP BY vs HAVING; JPQL vs native SQL |
| `open-in-view: false` and LAZY | What is the N+1 problem? What is LazyInitializationException? |
| Tests | How do you test layers differently? |

## 17. Feature: Employers and payroll-deduction repayment

### Schema (`V2__employers_and_payroll.sql`)

- `employers(id, name unique, payroll_day 1–28, active, created_at)`.
- `employees.employer_name` replaced by `employer_id` FK; existing names migrated into `employers`, then the old column dropped in the same migration. Unique key becomes `(employer_id, employee_code)`.
- `payroll_runs(employer_id, month YYYY-MM, settled_count, total_amount, created_at)` with unique `(employer_id, month)`.
- Seeds system user `system@salary-advance.local` for automated history rows.

### API additions

| Method | Path | Role | Notes | Success |
|---|---|---|---|---|
| POST | `/admin/employers` | ADMIN | Body: name, payrollDay | 201 |
| GET | `/admin/employers` | ADMIN | Paginated; filter `active` | 200 |
| GET | `/admin/employers/{id}` | ADMIN | | 200 |
| PATCH | `/admin/employers/{id}` | ADMIN | Partial: name, payrollDay, active | 200 |
| POST | `/admin/payroll-runs/{employerId}` | ADMIN | Body: `{"month":"YYYY-MM"}`. Settles DISBURSED → REPAID for that employer only; history via system actor. Second call for same month returns stored summary with `replay=true` | 200 |

Employee create/list now uses `employerId` instead of `employerName`. Report aggregates group by employer id (and name).

### Scheduler

`payroll.scheduler.enabled` defaults to `false`. When enabled, a `@Scheduled` job calls the same payroll service for active employers whose `payroll_day` equals today’s UTC day-of-month (1–28).

## 18. Feature: Simulated bank partner for disbursement

### Schema (`V3__disbursement_partner.sql`)

- Extends status ENUMs with `DISBURSEMENT_PENDING` and `DISBURSEMENT_FAILED`.
- `disbursement_attempts(advance_id, attempt_no, partner_reference unique, outcome PENDING|SUCCESS|FAILURE|TIMEOUT, created_at)` with unique `(advance_id, attempt_no)`.

### Flow

1. Admin PATCHes status to `DISBURSEMENT_PENDING` (from `APPROVED` or `DISBURSEMENT_FAILED`).
2. Service commits PENDING + attempt row in transaction 1.
3. **Partner call runs outside that transaction** so a slow/hung bank call cannot hold row locks or keep a JDBC connection checked out.
4. Transaction 2 records SUCCESS→`DISBURSED`, FAILURE→`DISBURSEMENT_FAILED`, or TIMEOUT (attempt marked TIMEOUT, advance stays PENDING).
5. `POST /api/admin/advances/{id}/reconcile` looks up the partner by reference after a TIMEOUT.
6. Max 3 attempts; a fourth start returns 409. Partner reference is `{advanceId}-{attemptNo}`; repeated calls with the same reference return the same outcome.

`PartnerClient` + `SimulatedPartnerClient` (rates + seed via `partner.simulated.*`).
