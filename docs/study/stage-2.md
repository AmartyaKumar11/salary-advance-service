# Stage 2 — Errors and security

## JWT flow step by step

1. Login verifies email/password with BCrypt and calls `JwtService.issueToken`.
2. The token is HS256-signed with claims: `sub` (user id), `role`, `iat`, `exp` (15 minutes).
3. The client sends `Authorization: Bearer <token>`.
4. `JwtAuthFilter` parses and verifies the signature/expiry, loads the user, and sets a `UsernamePasswordAuthenticationToken` with `UserPrincipal` into `SecurityContextHolder`.
5. URL rules and `@EnableMethodSecurity` then authorize; missing/invalid auth hits the entry point (401), wrong role hits the access-denied handler (403).

## 401 vs 403

- **401 Unauthorized** — no valid authentication (missing, expired, or tampered token).
- **403 Forbidden** — authenticated, but the role/permission is insufficient (e.g. EMPLOYEE on `/api/admin/**`).

## Why CSRF can be off when stateless

CSRF exploits browser cookie sessions that the browser attaches automatically. This API is cookie-less and Bearer-token based, so there is no ambient session cookie to forge; CSRF is disabled with that reason documented.

## Why BCrypt not SHA-256

SHA-256 is fast and unsalted by default — good for integrity, bad for password storage. BCrypt is deliberately slow and salted, which raises the cost of offline cracking.

## What ProblemDetail is

RFC 7807 JSON error body (`application/problem+json`) with `type`, `title`, `status`, `detail`, `instance`. Spring 6 builds it natively; one `@RestControllerAdvice` maps exceptions to a consistent client-visible shape.

## Interview questions

**Q1: Walk through JWT authentication in this app.**  
Login issues a signed token; each request’s Bearer token is verified in `JwtAuthFilter`, which sets `Authentication` in the security context; authorization rules then allow or deny.

**Q2: When do you return 401 vs 403?**  
401 when the caller is not authenticated. 403 when they are authenticated but lack the required role.

**Q3: Why BCrypt for passwords?**  
It is a slow, salted adaptive hash designed for password storage, unlike fast digests like SHA-256.
