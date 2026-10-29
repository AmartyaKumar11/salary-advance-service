# Salary Advance Service

Backend REST API where employees request a salary advance and admins approve, disburse, and close it. Built as a Java/Spring Boot portfolio project focused on correct money-adjacent state changes under retries and concurrency.

## Stack

- Java 21, Spring Boot 3.5.x, Maven Wrapper
- MySQL 8 + Flyway (`ddl-auto: validate`)
- Spring Security + JWT (HS256) + BCrypt
- JUnit 5, Mockito, MockMvc, `@DataJpaTest` (H2 MySQL mode)

## Prerequisites

- JDK 21 (`JAVA_HOME` set)
- MySQL 8.0+ with database `salary_advance`
- A DB user with rights on that database

## Setup

```powershell
copy .env.example .env
# Edit .env: DB_URL, DB_USERNAME, DB_PASSWORD, JWT_SECRET (>=32 bytes), ADMIN_EMAIL, ADMIN_PASSWORD
```

`application-dev.yml` imports `.env` via `spring.config.import: optional:file:.env[.properties]`.

## Run

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

Health: `GET http://localhost:8080/actuator/health`

## Test

```powershell
.\mvnw.cmd test
.\mvnw.cmd clean verify
```

## Docker Compose

Requires Docker Desktop (or Engine + Compose plugin). Uses values from `.env`.

```powershell
docker compose config          # validate compose file
docker compose up --build      # MySQL + app; app waits for healthy MySQL
```

App: `http://localhost:8080` — health at `/actuator/health`. Stop with `docker compose down`.

## Endpoints

| Method | Path | Role | Notes |
|---|---|---|---|
| POST | `/api/auth/register` | public | Create EMPLOYEE user |
| POST | `/api/auth/login` | public | JWT access token |
| GET | `/api/employees/me` | EMPLOYEE | Own profile |
| POST | `/api/admin/employers` | ADMIN | Create employer |
| GET | `/api/admin/employers` | ADMIN | List employers |
| PATCH | `/api/admin/employers/{id}` | ADMIN | Update employer |
| POST | `/api/admin/employees` | ADMIN | Create employee (`employerId`) |
| GET | `/api/admin/employees` | ADMIN | Paginated list + filters |
| PATCH | `/api/admin/employees/{id}` | ADMIN | Partial update |
| POST | `/api/advances` | EMPLOYEE | Idempotent create (`Idempotency-Key`) |
| GET | `/api/advances` | EMPLOYEE/ADMIN | List (scoped by role) |
| GET | `/api/advances/{id}` | EMPLOYEE/ADMIN | Detail + history |
| PATCH | `/api/admin/advances/{id}/status` | ADMIN | State machine; use `DISBURSEMENT_PENDING` to pay out |
| POST | `/api/admin/advances/{id}/reconcile` | ADMIN | Resolve TIMEOUT via partner lookup |
| POST | `/api/admin/payroll-runs/{employerId}` | ADMIN | Settle DISBURSED → REPAID for month |
| GET | `/api/admin/reports/summary` | ADMIN | Aggregates by employer id |
| GET | `/actuator/health` | public | Liveness |

Walk the happy path with `requests.http` (VS Code REST Client).

## Architecture

Package-by-feature under `com.example.salaryadvance`:

`auth` → `employer` → `employee` → `advance` → `partner` → `payroll` → `report`, plus `security`, `config`, `common`.

Typical request: Controller (DTO + auth) → Service (`@Transactional`, business rules) → Repository/JPA → DTO response. Entities never leave the service layer. Advance create locks the employee row (`PESSIMISTIC_WRITE`), enforces the 40% outstanding limit, and records status history in the same transaction.
