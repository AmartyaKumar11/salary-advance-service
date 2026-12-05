# Salary Advance Service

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
| Tests | JUnit 5, Mockito, MockMvc, `@DataJpaTest`, H2 in MySQL mode, spring-security-test |
| Container | Multi-stage Dockerfile (Maven 3.9.9 / Temurin 21 JRE), docker-compose with MySQL 8 |

## Architecture

Package-by-feature under `com.example.salaryadvance`:

| Package | Responsibility |
|---|---|
| `auth` | `User` entity, `Role` enum, register/login (`AuthController`, `AuthService`) |
| `security` | `JwtService` (issue/parse tokens), `JwtAuthFilter` (Bearer token → `SecurityContext`), 401/403 ProblemDetail handlers, `UserPrincipal` |
| `config` | `SecurityConfig` (stateless filter chain, URL rules, BCrypt), typed properties (`JwtProperties`, `AdminProperties`), dev-profile admin seeding (`AdminSeedRunner`) |
| `common` | `GlobalExceptionHandler`, typed exceptions, paging helpers (`PageRequestFactory`, `PageResponse`) |
| `employer` | Employer CRUD (name, payroll day, active flag) |
| `employee` | Employee profiles linked to a `User` and an `Employer`; admin CRUD and `GET /me` |
| `advance` | Advance requests: idempotent create, 40% limit, state machine, status history |
| `partner` | Disbursement through `PartnerClient` (`SimulatedPartnerClient` implementation), attempt tracking, retry limit, timeout reconciliation |
| `payroll` | Payroll run per employer and month: settles `DISBURSED` → `REPAID`, idempotent per (employer, month); optional cron scheduler |
| `report` | Admin summary: per-employer aggregates and frequent requesters (last 30 days) |

Request flow: Controller (DTO validation + authenticated principal) → Service (`@Transactional`, business rules) → Spring Data repository → DTO record response. Entities are never returned from the API.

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

`requests.http` (VS Code REST Client / IntelliJ HTTP client) walks the happy path end to end.

### Docker Compose (alternative)

Uses the values in `.env`:

```bash
docker compose up --build    # MySQL 8 + app; app waits for MySQL healthcheck
docker compose down
```

## REST endpoints

All paths except `/api/auth/**` and `/actuator/health|info` require `Authorization: Bearer <jwt>`. `/api/admin/**` requires role `ADMIN`. Errors are returned as `application/problem+json`.

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/auth/register` | public | Register a user with role `EMPLOYEE` (email, password ≥ 8 chars) → 201 |
| POST | `/api/auth/login` | public | Exchange email/password for `{accessToken, tokenType, expiresInSeconds}` (15 min) |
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

## Tests

Tests run on H2 (MySQL mode) with the `test` profile, so no MySQL or env vars are needed:

```bash
./mvnw test              # unit + integration tests
./mvnw clean verify      # full build
```

Coverage includes the JWT service, auth endpoints, the advance state machine, idempotent create and replay, the 40% limit under concurrent requests, repository queries and constraints, disbursement success/failure/retry/timeout/reconcile, payroll idempotency and reporting aggregates.

## Further reading

- `SPEC.md`: full functional specification
- `docs/decisions.md`: decisions not covered by the spec
