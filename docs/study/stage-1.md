# Stage 1 — Schema, entities, repositories

## Why Flyway

Schema changes are checked-in SQL files with ordered versions. Every environment applies the same migrations, so local MySQL and production stay aligned. Reviews can read the exact DDL instead of inferring it from entity annotations.

## Why `ddl-auto: validate`

Hibernate must not create or alter tables. After Flyway runs, Hibernate checks that entity mappings match the live schema and aborts startup on mismatch. That catches a forgotten migration before traffic hits a broken mapping.

## What LAZY means and LazyInitializationException

`FetchType.LAZY` means the association proxy is not loaded until first access. With `open-in-view: false`, that access must happen inside an open persistence context (usually a `@Transactional` service method). Touching a lazy association after the session closes throws `LazyInitializationException`.

## What the unique constraint protects

`uq_advance_employee_key` on `(employee_id, idempotency_key)` makes idempotent create safe under concurrency: a second insert with the same key fails at the database, and the service re-reads the winner and returns a replay.

## What each index serves

- `idx_advance_employee_status` — employee list filtered by status (own advances).
- `idx_advance_status_requested` — admin queues ordered by status and request time.
- `idx_hist_advance` — load history for one advance without scanning the whole history table.

## Why BigDecimal

Binary floating point (`double`) cannot represent most decimal currency values exactly. `BigDecimal` with scale 2 plus MySQL `DECIMAL(12,2)` keeps money exact for sums and limit checks.

## Interview questions

**Q1: Why not let Hibernate create tables with `ddl-auto: update`?**  
Schema becomes an undocumented side effect of entities. Flyway gives reviewed, versioned SQL and `validate` fails fast when code and DB disagree.

**Q2: What is LazyInitializationException?**  
Accessing a LAZY association after the EntityManager/session is closed. Fix by loading needed data inside a transaction (join fetch, DTO projection, or explicit initialization).

**Q3: Why a composite unique key on (employee_id, idempotency_key)?**  
It enforces “at most one create per key per employee” even when two requests race, which is the foundation of safe idempotent POST handling.
