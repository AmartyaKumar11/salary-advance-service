# Stage 3 — Employees and advances

## One POST /api/advances walk-through

1. `AdvanceController` reads the JWT principal and required `Idempotency-Key`, validates the body.
2. `AdvanceService.create` validates the key length, then delegates to `AdvanceCreateTx`.
3. `AdvanceCreateTx` loads the employee, then `findByIdForUpdate` (`SELECT ... FOR UPDATE`).
4. Rejects inactive employees (403). Builds SHA-256 fingerprint. If the same key exists with the same fingerprint → replay; different fingerprint → 422.
5. Sums outstanding (REQUESTED/APPROVED/DISBURSED), checks 40% salary limit → 422 with limit/headroom if over.
6. Inserts `advance_requests` and the first `advance_status_history` row (from_status null → REQUESTED) in the same transaction.
7. On unique-key race, `DataIntegrityViolationException` is caught; `AdvanceIdempotencyLookup` re-reads in `REQUIRES_NEW` and returns replay.
8. Controller returns 201 + Location, or 200 + `Idempotent-Replay: true`.

## Why the lock and insert share a transaction

The outstanding sum is only safe if no other transaction can insert another open advance for the same employee between the check and the insert. The pessimistic lock is held until commit, so both the check and insert must be one `@Transactional` unit.

## Idempotency in plain words

The client sends a key that means “treat this create as the same logical request.” Same key + same payload → return the original. Same key + different payload → refuse. Duplicate in-flight creates collapse via the unique constraint.

## Optimistic vs pessimistic locking

- **Pessimistic** (`FOR UPDATE`) on employee create path: block concurrent writers before they compute the limit.
- **Optimistic** (`@Version` on advance): status transitions fail with 409 if another writer already changed the row.

## Why a Map-based state machine

Allowed edges live in one place (`EnumMap`), so illegal transitions are data, not nested if/else. Easy to read in an interview and hard to miss a branch.

## Interview questions

**Q1: Why FOR UPDATE when creating an advance?**  
So two concurrent creates for one employee cannot both pass the outstanding-limit check before either inserts.

**Q2: What does an idempotency key buy you?**  
Safe retries: network timeouts can resend the same request without creating a second advance.

**Q3: Optimistic vs pessimistic locking here?**  
Pessimistic serializes limit checks on create; optimistic detects concurrent status updates via `@Version`.

**Q4: Why write history in the same transaction as the status change?**  
Audit and state stay consistent — you never commit a new status without its history row (or roll both back).

**Q5: Why return 404 (not 403) for another employee’s advance?**  
Avoid leaking that the resource exists to someone who must not know about it.
