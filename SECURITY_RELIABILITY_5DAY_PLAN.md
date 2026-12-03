# 5-Day Security & Reliability Hardening Plan (Tatkal Booking Engine)

Scope: backend Spring Boot + frontend React/Vite. Each day is shippable and testable.

## Day 1 — Identity, Authentication & Authorization (Zero Trust Entry)
- Enforce JWT in HttpOnly, Secure, SameSite cookie; remove Bearer fallback in prod.
- Short-lived access tokens (15 min) + rotating refresh tokens stored server-side (Redis) with reuse detection.
- Role-based access control via `@PreAuthorize` on every controller; deny by default.
- Brute-force protection: Redisson token bucket per IP + per account; temporary lockout after N failures.
- Password policy + BCrypt cost factor 12; account enumeration prevention (uniform error messages).
- CORS allow-list (no wildcard) and CSRF double-submit token for state-changing routes.
- Secrets in AWS Secrets Manager / env; no secrets in git; rotate JWT signing key.
- Tests: security slice tests for 401/403, token expiry, role escalation.

## Day 2 — Input Validation, Data Protection & API Hardening
- Bean Validation on all DTOs (`@NotBlank`, `@Email`, size limits, `@Pattern`).
- Centralized exception handler returns sanitized errors (no stack traces).
- SQL injection prevention: JPA parameterized queries only; ban native string concat.
- XSS prevention: output encoding on frontend; CSP headers; sanitize free-text fields.
- Rate limiting at API Gateway + app (Redisson RRateLimiter per user/IP/route).
- Request size limits, timeout (server + client), max header size.
- PII masking in logs (email/phone partial); GDPR delete endpoint.
- Dependency scanning (OWASP Dependency-Check) in CI; container image scanning.
- Tests: validation fuzz tests, SQLi/XSS payload rejection, rate-limit 429.

## Day 3 — Concurrency, Inventory Integrity & Transactional Safety
- Atomic seat holds via Redis Lua scripts (no race conditions).
- Distributed locks with Redisson (lease time, watchdog) around critical sections.
- Idempotency keys for booking/payment requests (Redis + DB unique constraint).
- Optimistic locking (`@Version`) on JPA entities; retry on conflict.
- Read/write DB routing (primary for writes, replica for reads) with fallback.
- Transaction boundaries: `@Transactional` only at service layer; read-only routing.
- Deadlock prevention: consistent lock ordering; timeouts.
- Tests: concurrency stress test (10k simultaneous holds), idempotency replay test.

## Day 4 — Resilience, Messaging & Failure Containment
- Circuit breakers (Resilience4j) around DB/Redis/Kafka/external payments.
- Retries with exponential backoff + jitter; bulkheads (thread pools) per dependency.
- Timeouts everywhere (HTTP, DB, Redis, Kafka); graceful shutdown.
- Kafka: DLQ, retry topics, poison-pill handling, idempotent consumers.
- Outbox pattern for reliable event publishing; exactly-once semantics where needed.
- Health/readiness probes; autoscaling on Kafka lag + CPU.
- Chaos testing: kill replica, network partition, latency injection.
- Tests: resilience integration tests with Testcontainers.

## Day 5 — Observability, Compliance & Disaster Recovery
- Structured JSON logging + MDC traceId/userId propagation (HTTP→Kafka→worker).
- Micrometer/Prometheus metrics: p95/p99 latency, Hikari pool usage, JVM, Kafka lag.
- Distributed tracing (OpenTelemetry) with trace context propagation.
- Dashboards + alerts (Grafana): error rate, latency SLO, pool exhaustion, consumer lag.
- Backups: automated PG backups, point-in-time recovery, Redis AOF/RDB.
- DR runbook: RTO/RPO targets, failover rehearsal, multi-AZ.
- Security headers (HSTS, X-Frame-Options, X-Content-Type-Options), TLS 1.3 only.
- Final penetration test + load test at Tatkal peak; sign-off checklist.

## Cross-Cutting Acceptance Criteria
- All endpoints require auth except health/login/register.
- No PII in logs; all secrets externalized.
- p99 booking latency < 2s at 10k RPS; zero double-booking under stress.
- Observability: every request traceable end-to-end by traceId.
- CI gates: tests, SAST, dependency scan, container scan.