# Stage 5 — Test hardening

## Audit vs SPEC §12

| Requirement | Coverage |
|---|---|
| Mockito: limit calculation | `AdvanceServiceUnitTest` |
| Mockito: legal/illegal transitions | `AdvanceStateMachineTest` + transition unit test |
| Mockito: replay vs mismatch | `AdvanceServiceUnitTest` |
| JwtService issue/validate/expired/tampered | `JwtServiceTest` |
| `@DataJpaTest` outstanding sum | `AdvanceRequestRepositoryTest` |
| `@DataJpaTest` unique (employee, key) | `AdvanceRequestRepositoryTest` |
| `@DataJpaTest` report aggregation | `ReportRepositoryTest` |
| Web: 401 without token | `AuthControllerTest` |
| Web: 403 employee on admin | `AdvanceFlowIntegrationTest` |
| Web: 400 validation | edge + auth tests |
| Web: 201 then 200 replay | `AdvanceFlowIntegrationTest` |
| Web: 409 illegal transition | `AdvanceFlowIntegrationTest` |
| Web: 404 other employee’s advance | `AdvanceFlowIntegrationTest` |
| Concurrency: two threads, one success | `AdvanceConcurrencyTest` |
| Edge: amount/key/JWT/inactive/unknown field | `AdvanceEdgeCaseTest` |

## What each test type proves

- **Unit (Mockito)** — pure business rules without Spring/DB; failures pinpoint service/state-machine logic.
- **Slice (`@DataJpaTest`)** — queries, constraints, and mappings against H2; not the HTTP stack.
- **Full context (`@SpringBootTest` + MockMvc)** — security filters, validation, JSON, and status codes together.

## What Mockito is doing

It replaces collaborators with controllable doubles. Stub `when(...).thenReturn(...)`, exercise the class under test, then `verify` interactions. You prove the unit’s decisions, not the database.

## Why the concurrency test is hard

Timing races: without a real barrier both threads may run sequentially and both “succeed” or both miss the lock path. H2’s locking is not MySQL `FOR UPDATE`. The test uses distinct idempotency keys and amounts that individually fit but jointly exceed the limit, then asserts exactly one `BusinessRuleViolationException`.

## Interview questions

**Q1: Unit vs slice vs full Spring test?**  
Unit = isolated class with mocks. Slice = one layer (e.g. JPA) with a partial context. Full = nearly production wiring including security.

**Q2: Why mock repositories in AdvanceService unit tests?**  
To assert limit/idempotency/transition logic without DB flakiness or slow startup.

**Q3: What makes concurrency tests flake?**  
Scheduling non-determinism and DB lock differences; keep assertions on outcomes (counts), not timing, and document H2 vs MySQL limits.
