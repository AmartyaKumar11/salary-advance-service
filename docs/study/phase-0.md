# Phase 0 — Correctness fixes

## Code walkthrough

1. **V4 (`V4__system_actor_unusable_password.sql`)** updates one row: the system actor's `password_hash` becomes the BCrypt hash of a random 64-character secret that was generated once and thrown away. V2 had seeded the well-known hash of `password`. Applied migrations are never edited (Flyway checksums would fail), so the fix is a new version.
2. **Lock first (`AdvanceCreateTx.create`)**:
   - Old: `findByUserId` (plain read) → `findByIdForUpdate` (locking read) → sum outstanding (plain read).
   - New: `findByUserIdForUpdate` (`@Lock(PESSIMISTIC_WRITE)`, `where e.user.id = :userId`) is the first statement, then the idempotency lookup and the sum.
   - Why it matters on MySQL: InnoDB `REPEATABLE READ` creates the transaction's read view at the first *non-locking* read. In the old order that read happened before we waited for the lock, so after the other request committed and released the lock, our sum still read the old snapshot and could miss its advance. A locking read always reads the latest committed row, and the first plain read now happens after we hold the lock.
3. **Payroll loser path (`PayrollService` + `PayrollRunTx`)**:
   - `PayrollRunTx.run` (`@Transactional`): find employer → existing run? replay : `executeNewRun`.
   - `executeNewRun` inserts the `payroll_runs` row first (the claim), then flips `DISBURSED → REPAID`, writes history, and records the totals on the claimed row.
   - `PayrollService.run` (no transaction) calls it and catches `DataIntegrityViolationException` *outside*; then `PayrollRunTx.findExisting` reads the winner in a new read-only transaction and returns it with `replay: true`.
4. **Lock failures → 409**: `GlobalExceptionHandler.handlePessimisticLock` turns `PessimisticLockingFailureException` (lock-wait timeout, deadlock victim; `CannotAcquireLockException` is a subtype) into `409 Lock conflict` with a retry hint, and logs only the exception class.
5. **Cleanups**: dead limit logic and the unused `UserRepository` out of `AdvanceService`; no-op `catch (e) { throw e; }` out of `AdvanceStatusTx`; one `return ResponseEntity.ok(...)` in `AdminPayrollController`; `JwtService` has no fallback secret and needs no `Environment`, so the test secret exists only in `application-test.yml`.

## Proof the payroll bug was real

`PayrollServiceTest.concurrentLoserReturnsWinnersSummaryAndLeavesNoPartialSettlement` holds an uncommitted winner row in a second transaction, starts the service, then commits the winner. Run against the **old** `PayrollService` (catch inside the transaction), it failed:

```
java.util.concurrent.ExecutionException: org.hibernate.AssertionFailure: Entry for instance of
'com.example.salaryadvance.payroll.PayrollRun' has a null identifier
(this can happen if the session is flushed after an exception occurs)
```

With the fix it passes, and the log shows the loser really hit `uq_payroll_employer_month` (`SQL Error: 23505`) rather than finding the winner on its first lookup. The test also asserts the loser's settlement rolled back whole: the advance is still `DISBURSED` and no `REPAID` history row exists.

What was **not** run in Phase 0: the lock-first fix against real MySQL concurrency. H2 does not reproduce the REPEATABLE READ snapshot problem; Phase 1 adds that Testcontainers test and the before/after proof. V4 itself was verified on MySQL 8 through Docker Compose (v3 → v4, Hibernate `validate` passed, old login returns 401).

## Interview questions

**Q1: Why must the `FOR UPDATE` be the first statement in the transaction?**  
In MySQL REPEATABLE READ, the first plain `SELECT` fixes the snapshot for the rest of the transaction. If that happens before you wait for the lock, everything you read after acquiring the lock is still the pre-wait snapshot, so you check the limit against stale data. Locking reads see the latest committed version; take the lock first, then do plain reads.

**Q2: Why can't you catch `DataIntegrityViolationException` inside the transaction and carry on?**  
The failed flush leaves the Hibernate session in an inconsistent state (here, a `PayrollRun` with a null id still queued), and Spring has already marked the transaction rollback-only. The next query flushes again and throws, or the commit throws `UnexpectedRollbackException`. Let the transaction die and handle the conflict in a new one.

**Q3: Why insert the payroll run row first instead of last?**  
It turns the unique key into a claim. A concurrent run blocks on that insert before it has locked or written anything, so it cannot deadlock against the winner and it rolls back cleanly. In the old order, the loser's history inserts took shared FK locks on the same advance rows the winner had to update.

**Q4: Why not insert the run row in a `REQUIRES_NEW` transaction?**  
That commits the claim separately from the settlement. A crash in between leaves a committed run saying "0 settled" while the advances are still `DISBURSED`, and every replay returns that wrong summary. The claim and the settlement must commit or roll back together.

**Q5: 409 or 503 for a lock-wait timeout?**  
409: the request collided with another request on the same data, the transaction rolled back, and retrying is safe. That matches the optimistic-lock 409 already in place. 503 says "the server is unavailable", which is the wrong message and may trip load-balancer or client circuit breakers.

**Q6: Why was a fallback JWT secret in main code a problem if it only applied to the test profile?**  
A known secret compiled into the artifact is one wrong profile flag away from signing production tokens. Test-only values belong in test configuration, and the service should fail fast when the secret is missing.

## Break-it experiments

1. **Stale snapshot (needs MySQL):** put back the plain `findByUserId` before the locking read, fire N concurrent creates with different keys whose sum exceeds 40%, and count how many succeed. Expected: more than allowed on MySQL; still exactly-one on H2. (Phase 1 automates this.)
2. **In-transaction catch:** add `@Transactional` back to `PayrollService.run`, then run `PayrollServiceTest`. The loser test fails again, now with `UnexpectedRollbackException` or the Hibernate `AssertionFailure`.
3. **Claim last:** move `saveAndFlush(new PayrollRun(...))` after the settle loop and run two payroll runs concurrently on MySQL. Expected: a deadlock in `SHOW ENGINE INNODB STATUS`, with the victim getting `409 Lock conflict` (not run yet).
4. **Lock timeout:** in a MySQL session, `BEGIN; SELECT * FROM employees WHERE user_id = ? FOR UPDATE;` and hold it. Expected: `POST /api/advances` for that user waits `innodb_lock_wait_timeout` seconds (default 50), then returns `409 Lock conflict` (not run yet).
5. **No fallback secret:** blank `app.jwt.secret` in `application-test.yml`. Every Spring test fails at startup with `JWT_SECRET must be set and at least 32 bytes`.
6. **V4:** on a database at v3, log in as `system@salary-advance.local` / `password` (200), start the app to apply V4, then try again (401).
