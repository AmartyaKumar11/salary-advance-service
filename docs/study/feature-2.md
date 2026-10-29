# Feature 2 — Simulated bank partner for disbursement

## Code walkthrough

1. **V3** adds `DISBURSEMENT_PENDING` / `DISBURSEMENT_FAILED` to ENUMs and creates `disbursement_attempts`.
2. **State machine** no longer allows `APPROVED → DISBURSED`. Admin moves to `DISBURSEMENT_PENDING`; partner outcomes move to `DISBURSED` or `DISBURSEMENT_FAILED`; failed advances may retry PENDING up to 3 attempts.
3. **`DisbursementService.start`**:
   - `DisbursementTx.markPending` (TX1): assert transition, enforce max attempts, set PENDING, history row, insert attempt with reference `{id}-{n}`.
   - Comment: partner call is **outside** the transaction.
   - `PartnerClient.disburse(reference, amount)`.
   - `DisbursementTx.applyPartnerResult` (TX2): map SUCCESS/FAILURE/TIMEOUT.
4. **TIMEOUT** leaves the advance PENDING; `reconcile` calls `partnerClient.lookup(reference)` and applies the stored outcome.
5. **`SimulatedPartnerClient`** memoizes outcomes by reference (idempotent retries) using configurable failure/timeout rates and a seed.

## Interview questions

**Q1: Why not call the partner inside `@Transactional`?**  
External I/O can be slow or hang. Holding a DB transaction (and row locks) open during that wait burns pool connections and blocks other writers. Commit PENDING first, then call out, then record the result.

**Q2: What does TIMEOUT mean here?**  
The partner did not confirm success or failure in time. The attempt is recorded as TIMEOUT; the advance stays PENDING until reconcile asks for the final outcome by the same reference.

**Q3: How do partner idempotency references help?**  
Retries with the same `{advanceId}-{attemptNo}` must not create a second transfer. The simulated client returns the original outcome for a known reference.

**Q4: Why cap retries at 3?**  
Bounds operational cost and infinite admin hammering after repeated failures; further starts return 409.

**Q5: Who may set DISBURSED?**  
Only the partner result path—not a raw admin PATCH—so operators cannot skip the bank step.

## Break-it experiments

1. Force `failure-rate=1.0`, start disbursement three times, confirm fourth returns 409.
2. Force `timeout-rate=1.0`, start, confirm PENDING + TIMEOUT attempt, then reconcile to SUCCESS after changing lookup stub.
3. Call `disburse` twice with the same reference on `SimulatedPartnerClient` — outcomes must be identical.
