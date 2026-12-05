# Phase 1 — Real-database tests (Testcontainers + MySQL 8.4)

## Code walkthrough

1. **`AbstractMySqlIntegrationTest`** (`src/test/.../support`):
   - `@Tag("mysql")`, `@SpringBootTest`, `@AutoConfigureMockMvc`, `@ActiveProfiles("mysql-it")`.
   - A `static final MySQLContainer` started in a static block: the *singleton container* pattern. Every subclass shares one container, and because their Spring config is identical they also share one cached application context.
   - `@DynamicPropertySource` points `spring.datasource.*` at the container. Flyway and `ddl-auto=validate` come from `application.yml` unchanged, so every run migrates V1–V4 and Hibernate validates the result.
   - `rootConnection()` opens a root JDBC connection outside the app's pool for diagnostics and for creating throwaway databases.
2. **`MySqlFixtures`** creates users, employers, employees and advances with unique names, because the database is shared by every test class and never reset.
3. **`MySqlLocks.awaitLockWaits(n, timeout)`** polls `performance_schema.data_lock_waits` until `n` transactions are blocked. Tests use it to *know* an interleaving happened instead of sleeping and hoping. On timeout it dumps `innodb_trx` and `SHOW FULL PROCESSLIST`.
4. **Build split** (`pom.xml`): surefire `groups`/`excludedGroups` come from properties. By default `mysql` is excluded; `-Pmysql-tests` runs only it; `-Pall-tests` runs everything.
5. **The tests:**

| Class | What it proves on real InnoDB |
|---|---|
| `AdvanceLimitRaceMySqlTest` | 8 concurrent creates (different keys, 1000.00 each, limit 4000.00): exactly 4 accepted, outstanding = 4000.00. Repeated 5×. |
| `AdvanceIdempotencyMySqlTest` | 8 concurrent creates with the **same** key: 1 advance row, 1 history row, 1 non-replay, 7 replays with the same id. |
| `AdvanceStatusConflictMySqlTest` | APPROVED and REJECTED PATCHes on one advance, forced to overlap: one `200`, one `409 Concurrent update`, `version = 1`, one history row. |
| `PayrollConcurrencyMySqlTest` | 6 concurrent first runs: one run row, each advance REPAID once. Deterministic variant: the service blocks on an uncommitted winner row, then returns the winner's summary and changes nothing. |
| `FlywayMigrationsMySqlTest` | Fresh database at V4 with all migrations `SUCCESS`, `flyway.validate()` passes, system actor hash is not the public one. Upgrade path: migrate a throwaway DB to V1, insert legacy employees with `employer_name`, migrate to latest, and check employers are created, every employee is mapped, the column is dropped and V4 applied. |

### How the 409 test forces the race

A raw JDBC transaction runs `SELECT id FROM advance_requests WHERE id = ? FOR UPDATE` and keeps it open. Then two PATCH requests start:

1. Their `findByIdWithEmployee` reads are plain consistent reads, so InnoDB MVCC does not block them; both see `status=REQUESTED, version=0`.
2. Both pass the state machine (REQUESTED → APPROVED and REQUESTED → REJECTED are both legal).
3. Both reach `UPDATE ... WHERE id=? AND version=0` and wait for the row lock.
4. The test waits until `performance_schema` shows 2 lock waits, then commits the holder.
5. One UPDATE gets the lock, matches `version=0`, and commits `version=1`. The other then re-evaluates its WHERE against the latest committed row (UPDATE uses a *current* read, not the snapshot), matches 0 rows, and Hibernate throws `StaleObjectStateException` → `ObjectOptimisticLockingFailureException` → `409 Concurrent update`.

## Proof: the stale-snapshot race fails on the old code

The Phase 0 fix made `findByUserIdForUpdate` the first statement in `AdvanceCreateTx.create`. To prove the new test catches the bug, the old order was put back temporarily (a 4-line patch adding a plain `findByUserId` read before the locking read), and only the race test was run:

```
./mvnw -B test -Pmysql-tests -Dtest=AdvanceLimitRaceMySqlTest

[ERROR] Tests run: 5, Failures: 5, Errors: 0, Skipped: 0 <<< FAILURE! -- in ...AdvanceLimitRaceMySqlTest
[outstanding after the race]
expected: 4000.00
 but was: 8000.00          (same in all 5 repetitions)
```

All 8 requests were accepted in every repetition: the limit was overdrawn by 100%. The file was then restored from a backup (`git diff` on it was empty), and the same command passed:

```
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0 -- in ...AdvanceLimitRaceMySqlTest
```

Why all 8 got through: each transaction's first plain read (`findByUserId`) created its REPEATABLE READ read view before any of the others committed. They then queued on the employee lock one by one, but each one's `SUM(amount)` read its own old view, which still showed 0 outstanding. On H2 the existing `AdvanceConcurrencyTest` never showed this, because H2 does not have InnoDB's snapshot-at-first-read behaviour.

## A testing trap found on the way

The first version of `MySqlLocks` polled `information_schema.innodb_trx WHERE trx_state = 'LOCK WAIT'` every 50 ms and timed out with "saw 0", while `SHOW FULL PROCESSLIST` clearly showed both UPDATEs in state `updating`, blocked on the holder. The InnoDB `INFORMATION_SCHEMA` transaction tables are served from a cache, and with tight polling that view never showed the new waiters. `performance_schema.data_lock_waits` reported them immediately, so the helper uses that.

## Interview questions

**Q1: Why Testcontainers instead of H2 for these tests?**  
The bugs live in engine behaviour: InnoDB REPEATABLE READ snapshots, gap and record locks, current reads in UPDATE, duplicate-key waits, and MySQL-specific DDL in migrations. H2 in "MySQL mode" emulates syntax, not locking semantics, so it passed the very code that overdrew the limit.

**Q2: Why a singleton container instead of `@Container` on each class?**  
`@Container` with `@Testcontainers` stops the container after each class. A new container means a new JDBC URL, so Spring cannot reuse its cached context: you pay MySQL startup plus Flyway plus context startup per class. One static container gives one startup per JVM (measured: ~24 s once, then ~1 s per class).

**Q3: Why not just `Thread.sleep` to create the race?**  
Sleeps make tests slow *and* flaky: on a slow CI runner the interleaving you wanted may not happen and the test passes for the wrong reason. Holding a real lock and waiting until the database reports N waiters makes the interleaving a fact, not a hope.

**Q4: Why does the second UPDATE see `version=1` when its transaction's snapshot says `version=0`?**  
`UPDATE` and `SELECT ... FOR UPDATE` do *current* reads of the latest committed row. Only plain `SELECT`s use the snapshot. That is exactly why optimistic locking works under REPEATABLE READ, and why the stale plain read was dangerous in the limit check.

**Q5: How do you keep a slow Docker suite from slowing everyone down?**  
Tag it and exclude it from the default build, give it a profile for opt-in runs, and run it in CI where Docker is available (planned for Phase 2). Developers still get the fast H2 feedback loop.

**Q6: Why test a Flyway *upgrade*, not only a fresh install?**  
Production databases are upgraded, not created. V2 contains a data migration (`employer_name` → `employers` + FK); a fresh install with empty tables never exercises it.

## Break-it experiments

1. **Bring the bug back:** add `employeeRepository.findByUserId(userId)` before `findByUserIdForUpdate` in `AdvanceCreateTx`, then run `./mvnw test -Pmysql-tests -Dtest=AdvanceLimitRaceMySqlTest`. Expected: 5/5 failures with 8000.00 (done above).
2. **Same run on H2:** with the bug back, run `./mvnw test -Dtest=AdvanceConcurrencyTest`. Expected: still passes, showing why H2 was not enough (not run).
3. **Remove `@Version`:** take `@Version` off `AdvanceRequest.version`, then run `AdvanceStatusConflictMySqlTest`. Expected: both PATCHes return 200 and the second silently overwrites the first, with two history rows (not run).
4. **Claim last:** move the payroll claim insert after the settle loop and run `PayrollConcurrencyMySqlTest` a few times. Expected: deadlock victims surface as `409 Lock conflict` / `CannotAcquireLockException` instead of replays (not run).
5. **innodb_trx trap:** switch `MySqlLocks` back to `information_schema.innodb_trx` with 50 ms polling. Expected: "saw 0" timeouts while the process list shows the waits (observed while building this phase).
6. **Per-class containers:** replace the static block with `@Testcontainers` + `@Container` on the base class, then compare total suite time (not run).
