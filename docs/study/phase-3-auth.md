# Phase 3 (auth) — login rate limiting and refresh tokens

Branch `phase-3-auth`, Flyway **V5**. Everything lives in the `auth` package (plus `AuthProperties`, a `Clock` bean and one exception handler). No new dependency, no new infrastructure.

## The picture

```
POST /api/auth/**  ──► IpRateLimitInterceptor ──► IpRateLimitTx.hit(ip)         (30 req/min/IP, auth_ip_hits)
                                   │
POST /login ──► AuthService.login ─┼─► LoginThrottle.acquire(email, ip)         (login_attempts)
                                   ├─► BCrypt (real hash, or a dummy for unknown emails)
                                   ├─► LoginThrottle.clear on success
                                   └─► RefreshTokenService.start ──► RefreshTokenTx.startFamily   (refresh_tokens)
POST /refresh ─► RefreshTokenService.refresh ─► RefreshTokenTx.rotate  (SELECT ... FOR UPDATE)
POST /logout  ─► RefreshTokenService.logout  ─► RefreshTokenTx.revokeFamilyOf
```

## File by file

| File | What it does | Why it is like this | What breaks if you remove it |
|---|---|---|---|
| `V5__auth_rate_limit_and_refresh_tokens.sql` | Three tables. `refresh_tokens.token_hash` is `UNIQUE` `VARCHAR(64)`; `replaced_by_id` is a self-FK `ON DELETE SET NULL`; `login_attempts` has an index on `(username, client_ip, attempted_at)`. | `VARCHAR`, not `CHAR`: Hibernate `validate` rejects `CHAR` for a `String`. `SET NULL` lets cleanup delete a token chain in any order. | Without the unique hash, lookup by hash could be ambiguous; without the index every login scans the table. |
| `config/AuthProperties` | `app.auth.*`: 5 failures / 900 s, 30 req / 60 s, refresh 7 days, retention 1 day. Access lifetime stays `app.jwt.expiration-seconds`. | Nothing hard-coded, so tests and deployments can change them. | Limits would be constants; the IP-cap test could not use 30 while other tests use 100000. |
| `config/AppConfig` (`Clock`) | `Clock.systemUTC()` bean. | Tests replace it (`TestClockConfig`, `@Primary`) and advance time instead of sleeping. | Lockout/expiry tests would need real waits. |
| `common/TooManyRequestsException` + handler | 429 `ProblemDetail`, `Retry-After` header, `retryAfterSeconds` property. | Same shape as every other error; one place formats it. | Rate limiting would need hand-written JSON in a filter. |
| `LoginAttempt`, `LoginAttemptRepository`, `LoginAttemptTx` | Insert-only attempt rows; each Tx method is its own transaction. | See "reserve-then-recount" below. | Wrap them in one transaction and MySQL serves a stale snapshot: the recount misses concurrent inserts. |
| `LoginThrottle` | `acquire`: count; if >= 5 → 429; insert; recount in a new tx; if > 5 → 429. `clear` on success. Deliberately **not** `@Transactional`. | Reserving the attempt before BCrypt bounds parallel guessing to 5 password checks. | Check-then-act: 20 parallel requests all see "0 attempts" and all get a BCrypt check. |
| `AuthService` | Normalizes email (`trim`, `toLowerCase(ROOT)`), throttles, checks BCrypt against the real or a **dummy** hash, clears, starts a session. | Unknown email must cost the same time and give the same body. | Unknown-user requests return in ~1 ms vs ~100 ms: an account-enumeration timing oracle. |
| `IpHitWindow`, `IpHitWindowRepository`, `IpRateLimitTx` | Fixed one-minute window per IP. Native `INSERT ... ON DUPLICATE KEY UPDATE hits = hits + 1`, then read the count. Returns the retry seconds instead of throwing. | Write first, read second: the upsert holds the row lock, so the read sees every earlier committed increment. Returning keeps the increment committed (a thrown exception would roll it back). | A read-then-write counter loses increments under concurrency. |
| `IpRateLimitInterceptor`, `AuthWebConfig` | MVC interceptor on `/api/auth/**`, keyed by `request.getRemoteAddr()`. | Interceptor exceptions reach `@RestControllerAdvice`; a servlet filter's would not. `X-Forwarded-For` is attacker-controlled, so it is ignored. | A spoofable header would let an attacker pick a fresh "IP" per request. |
| `RefreshTokenCodec` | 32 bytes from `SecureRandom`, base64url (43 chars); SHA-256 hex for storage. | 256-bit random input: a fast hash is safe. | Storing the raw token means a DB leak = every live session. |
| `RefreshToken`, `RefreshTokenRepository` | Entity; `findByTokenHashForUpdate` (`PESSIMISTIC_WRITE` → `SELECT ... FOR UPDATE`); bulk `revokeFamily`. | The lock serializes refreshes of one token. | Without it, 2-4 of 8 parallel refreshes succeeded in the test (double spend). |
| `RefreshTokenTx` | `startFamily`, `rotate`, `revokeFamilyOf`. Returns a `RefreshRotation` (ROTATED / INVALID / REUSED). | Separate bean = called through the transaction proxy (self-invocation rule, same as `AdvanceCreateTx`). The reuse outcome is *returned* so the family revoke commits. | Throwing inside the transaction would roll the family revoke back and the stolen session would stay alive. |
| `RefreshTokenService` | Maps outcomes to a response or one 401; logs reuse (ids only, never a token). | Orchestrator, not transactional. | n/a |
| `AuthController` + DTOs | `/login` (+IP), `/refresh`, `/logout` (204). `@Operation` annotations; `@SecurityRequirements` marks them public in OpenAPI. | Controller stays thin. | n/a |
| `AuthCleanupTx`, `AuthCleanupScheduler` | Purges old attempts, IP windows, expired tokens; off unless `app.auth.cleanup.enabled=true`. | Same opt-in style as `PayrollScheduler`. | Tables grow forever. |

### Reserve-then-recount, in detail

1. Count attempts for `(email, ip)` in the last 15 minutes. If 5 or more: 429, no write (a flood while locked costs one read).
2. Insert my attempt row and commit.
3. Count again **in a new transaction**. If more than 5: 429 (my row stays; it counts).
4. Only now run BCrypt. Success deletes all rows for the pair.

Every request that reaches step 4 committed its row before counting, so the *i*-th committed request sees at least *i* rows; at most 5 requests can see a count of 5 or less.

### Rotation, in detail

`rotate(token)` in one transaction: hash → `SELECT ... FOR UPDATE` → (unknown: 401) → (revoked: revoke whole family, commit, 401) → (expired: 401) → insert successor in the same family → mark old revoked with `replaced_by_id`. Eight racing refreshes: one gets the lock first and rotates; the other seven wait, then read a revoked row and take the reuse path, revoking the family. Final state is two rows, linked, both revoked. The client holding the winner's new token is logged out too; that is the documented price of reuse detection.

## Evidence

| Check | Result |
|---|---|
| `./mvnw clean verify` (H2) | 93 tests, 0 failures (the 68 original + 25 new) |
| `./mvnw clean verify -Pmysql-tests` (MySQL 8.4, Testcontainers) | 21 tests, 0 failures (11 original + 10 new) |
| Refresh race, 8 threads, 5 repetitions | 5/5: exactly 1x 200, 7x 401, 2 family rows both revoked, linked |
| Same test with the row lock removed (temporary) | 5/5 **failed**: 4, 3, 3, 2, 2 successful refreshes |
| Parallel lockout, 20 threads, 5 repetitions | 5/5: never more than 5 password checks (observed 0 or 1) |

## Likely interview questions

**1. Why store a hash of the refresh token, and why SHA-256 rather than BCrypt?**
If the table leaks, raw tokens would be live credentials; hashes are useless to the attacker. BCrypt exists to slow guessing of *low-entropy* secrets. These tokens are 256 random bits, so there is nothing to guess and a fast hash is safe. BCrypt would only add 100 ms to every refresh and prevent an indexed lookup by hash.

**2. Two requests present the same refresh token at the same instant. What happens?**
Rotation selects the row `FOR UPDATE`, so the second request blocks until the first commits. It then reads a revoked token and is treated as reuse: family revoked, 401. I proved it on real MySQL: 8 threads, exactly one 200. With the lock removed the same test shows 2-4 successes. H2 cannot show this.

**3. Why revoke the whole family on reuse, and isn't that bad for a legitimate double-refresh?**
A rotated token appearing again means two parties hold copies; I cannot tell which is the thief, so I end the session. A client that really sends two parallel refreshes is logged out; I accept that and documented it. A grace window would reduce it but also give a thief a window.

**4. How do you stop brute force without letting someone lock out a victim, and without revealing which accounts exist?**
The lock key is (normalized email, IP), so an attacker only locks themselves out of that account from their IP. Unknown emails go through the same throttle, the same BCrypt cost (a dummy hash) and the same response body, including the 429. Not solved: a botnet with many IPs, which the per-IP cap does not address.

**5. Why record the attempt before checking the password, and why a new transaction for the recount?**
Check-then-act is racy: 20 parallel guesses all read "0 attempts". Inserting first and recounting means at most 5 can see a passing count. The recount needs a new transaction because under MySQL REPEATABLE READ a transaction keeps the snapshot of its first read, so it would not see rows others committed meanwhile. It is the same stale-snapshot trap as the Phase 0 advance-limit bug.

**6. Why not trust `X-Forwarded-For`, and why MySQL instead of Redis?**
The header is set by the client unless a trusted proxy overwrites it; trusting it lets an attacker rotate fake IPs and bypass every limit. I use the socket address and document the proxy setup. MySQL because the brief said no new infrastructure and one instance is the target; the cost is one DB write per auth request and no distributed limiting. I would move the counter to Redis or the API gateway before scaling out.

## What this phase does not prove

See `docs/decisions.md` ("Not proven / not built"): single instance only, no distributed rate limiting, no device management, access tokens not revocable, possible (untested) deadlocks between a successful login's range delete and racing attempts.
