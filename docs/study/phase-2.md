# Phase 2 — Operations basics

## Code walkthrough

1. **CI** (`.github/workflows/ci.yml`): Temurin 21 with the Maven cache, then `./mvnw -B clean verify -Pall-tests`. That runs the H2 suite *and* the Testcontainers MySQL suite; `ubuntu-latest` ships Docker. On failure, `target/surefire-reports/` is uploaded as an artifact.
2. **`observability/CorrelationIdFilter`** (`OncePerRequestFilter`, `@Order(HIGHEST_PRECEDENCE)`):
   - `resolve(header)`: keep the client's `X-Request-Id` if it matches `[A-Za-z0-9._-]{1,64}`, otherwise generate a UUID.
   - `MDC.put("requestId", id)` and `response.setHeader("X-Request-Id", id)` *before* the chain, so even a 401 written by Spring Security has the header.
   - `finally { MDC.remove(...) }`: Tomcat reuses threads, so a forgotten MDC entry would leak into the next request.
3. **Logging config**:
   - `application.yml`: `logging.structured.format.console: ecs` (JSON for every profile that does not override it) and `logging.pattern.correlation: "[%X{requestId:-}] "` for plain text.
   - `dev`, `test`, `mysql-it`: `console: ""`, i.e. readable lines with `[requestId]`.
4. **Metrics**:
   - `advance/AdvanceMetrics`: `creations`, `replays`, `limit.rejections`. `partner/DisbursementMetrics`: `disbursement.outcomes{stage, outcome}`. All are registered in the constructor.
   - `AdvanceService.create` increments after `AdvanceCreateTx.create` returns (committed). The limit rule now throws `AdvanceLimitExceededException` (a subtype of `BusinessRuleViolationException`, still 422), which the service counts and rethrows.
   - `DisbursementService.start/reconcile` record the partner outcome after `applyPartnerResult` commits.
5. **Exposure**:
   - `application.yml`: Prometheus export off; actuator exposure `health,info`.
   - `application-metrics.yml`: `management.server.port=${MANAGEMENT_PORT:8081}`, exposure `health,info,prometheus`, export on.
   - `observability/ManagementPort` listens for `WebServerInitializedEvent` from the `management` namespace and remembers the bound port.
   - `SecurityConfig`: `requestMatchers(managementPort::matches).permitAll()` and `requestMatchers("/actuator/prometheus", ...).denyAll()` for everything else.

## Verified for real

| Check | Result |
|---|---|
| Compose (dev), `GET /actuator/health` | 200 `{"status":"UP"}` |
| `X-Request-Id: compose-check-1` | echoed back |
| Unauthenticated `GET /api/advances` | 401 **with** a generated UUID header (filter runs before security) |
| `GET /v3/api-docs` (dev) | 200 |
| `GET :8080/actuator/prometheus` | 401 |
| Jar with `metrics` profile: log format | every line ECS JSON; in-request lines have `"requestId":"verify-json-1"` |
| `:8091/actuator/prometheus` (management) | 200, 9 `salaryadvance_*` series at 0 |
| `:8090/actuator/prometheus` (app) | 401 |
| `:8090/actuator/health` (metrics profile) | 404, because actuator moved to 8091 |

Not run: the new CI workflow on GitHub (branch not pushed yet), a real Prometheus server scraping the endpoint, compose with the `metrics` profile.

## Two surprises worth remembering

1. **`_created` is reserved.** A counter named `salaryadvance.advances.created` was exported as `salaryadvance_advances_total`. OpenMetrics uses `<name>_created` for a counter's creation timestamp, and the Prometheus 1.x client strips the suffix. `PrometheusExposureTest` caught it; the counter is now `creations`.
2. **Not every log line can carry a request id.** Tomcat initialises the `DispatcherServlet` (and logs "Initializing Servlet") *before* the filter chain runs, so those lines have no MDC. Anything logged inside the chain (security, controllers, services, the exception handler) does.

## Interview questions

**Q1: Why put the correlation filter before Spring Security?**  
Authentication failures are some of the requests you most want to trace. If the filter ran after security, a 401 would have no id in the response or in the security logs.

**Q2: Why not trust any `X-Request-Id` from the client?**  
It is written into logs. Without validation a client can inject newlines (fake log lines) or huge values. A strict pattern and length cap keep it a harmless token, and generating our own otherwise keeps the field always present.

**Q3: Why clear the MDC in `finally`?**  
The MDC is thread-local and servlet containers pool threads. Without `remove`, the next request on that thread logs the previous request's id, which is worse than no id at all.

**Q4: Why JSON logs in production but not locally?**  
Log pipelines (ELK, Loki, Cloud Logging) index fields like `requestId` and `log.level` without regex parsing. Humans reading a terminal want short lines. Spring Boot 3.4+ supports both from configuration alone.

**Q5: Why a separate management port instead of protecting `/actuator/prometheus` with a JWT?**  
Scrapers poll every few seconds and cannot refresh a 15-minute token. The standard pattern is a port that is reachable only inside the cluster or Docker network. The application port additionally *denies* the endpoint, so a misconfigured exposure list still cannot make metrics public.

**Q6: Where exactly do you increment a business counter?**  
After the commit. If you count inside the transaction and it rolls back, the metric reports an advance that never existed. The orchestrator methods are deliberately non-transactional, so "after `*Tx.create` returns" means "after commit".

**Q7: Why pre-register counters with every tag combination?**  
A series that has never been incremented does not exist, so `rate()` and alerts return "no data" instead of 0, and dashboards show gaps. Eager registration makes 0 explicit.

## Break-it experiments

1. Move `@Order(HIGHEST_PRECEDENCE)` off the filter, or order it after security. `CorrelationIdIntegrationTest.unauthenticatedResponseStillCarriesRequestId` should fail. (Expected; not run.)
2. Delete the `finally` block. Under concurrency, logs show ids from earlier requests. (Expected; not run.)
3. Rename the creation counter back to `...created` and run `PrometheusExposureTest`; the series name disappears. (Observed while building this phase.)
4. Remove the `denyAll()` line and set `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=prometheus` without the metrics profile. `GET :8080/actuator/prometheus` is then only behind normal JWT auth, so any employee token could read metrics. (Expected; not run.)
5. Run the jar with `SPRING_PROFILES_ACTIVE=metrics` and `LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_SECURITY=DEBUG`, call any endpoint with `X-Request-Id: abc`, and grep the JSON for `"requestId":"abc"`. (Done; see table.)
6. Send `X-Request-Id: $(printf 'a\nb')`. The response header should be a fresh UUID, not your value. (Covered by `CorrelationIdFilterTest.replacesUnsafeOrOversizedClientIds`.)
