# Tatkal Booking Engine – Comprehensive Test Cases

This document is the master test plan for the security, performance and
resilience work. Each case lists **preconditions, steps, expected result,
pass/fail criteria and observability** so it can be executed manually or
automated.

---

## 0. Data pump (prerequisite for all load/perf cases)

### TC-000 – Seed dummy data
- **Preconditions**: Postgres running, migrations applied (Flyway V1..V6).
- **Steps**:
  1. `psql -h localhost -U tatkal -d tatkal -f loadtest/seed-dummy-data.sql`
  2. Verify counts: 10 trains, 20 inventory rows, 1000 users.
- **Expected**: No constraint violations; counts match.
- **Pass**: All three counts returned; `seats_available` >= 0.

### TC-001 – Seed via application (registration path)
- **Steps**: Run `loadtest/flood-test.mjs --users 50` which registers users through the API.
- **Expected**: 50 distinct users created; no 429/500.
- **Pass**: `users` table grows by 50.

---

## 1. Functional / security smoke

### TC-100 – Unauthenticated access denied
- **Steps**: `GET /api/users/me` without cookie/token.
- **Expected**: 401 JSON `ApiError`, no stack trace.
- **Pass**: status 401.

### TC-101 – RBAC: non-admin cannot hit admin endpoint
- **Steps**: Login as USER, `GET /api/admin/ping`.
- **Expected**: 403.
- **Pass**: 403.

### TC-102 – RBAC: admin can hit admin endpoint
- **Steps**: Create an ADMIN user (role ADMIN, non-default password), login, `GET /api/admin/ping`.
- **Expected**: 200.
- **Pass**: 200.

### TC-103 – Default admin password blocked at startup
- **Steps**: Insert an ADMIN user whose password hash equals the V3 default hash; restart app.
- **Expected**: Application fails to start with `IllegalStateException`.
- **Pass**: process exits 1, log contains "Startup blocked".

### TC-104 – Password hashing cost
- **Steps**: Register a user; inspect `password` column.
- **Expected**: BCrypt hash with cost factor 12 (`$2a$12$...` or `$2b$12$...`).
- **Pass**: hash prefix cost = 12.

### TC-105 – MFA setup + verify
- **Steps**: Enable MFA for a user, generate TOTP code, call `/api/auth/mfa/verify`.
- **Expected**: 200 and `mfa_enabled = true`.
- **Pass**: DB flag true.

### TC-106 – MFA login two-phase
- **Steps**: Login with MFA-enabled user -> receive `MFA_REQUIRED` + preAuthToken; then `/api/auth/login/mfa`.
- **Expected**: final response sets `tatkal_token` HttpOnly cookie.
- **Pass**: cookie present, `HttpOnly`, `SameSite=Lax`, `Path=/`.

### TC-107 – CSRF enforcement on state-changing route
- **Steps**: POST `/api/bookings` with valid JWT cookie but **no** `X-XSRF-TOKEN` header.
- **Expected**: 403.
- **Pass**: 403.

### TC-108 – CSRF happy path
- **Steps**: Read `XSRF-TOKEN` cookie from a prior GET, send as `X-XSRF-TOKEN` header on POST.
- **Expected**: request passes CSRF filter (may still fail auth/validation for other reasons, but not 403 CSRF).
- **Pass**: not 403 CSRF.

### TC-109 – CORS allow-list
- **Steps**: Preflight from `http://evil.com`.
- **Expected**: no `Access-Control-Allow-Origin: http://evil.com`.
- **Pass**: origin rejected.

---

## 2. Performance – millions of requests

### TC-200 – Baseline load (10k requests, TATKAL)
- **Command**: `node loadtest/load-test.mjs --url http://localhost:8080 --token <JWT> --train 1 --quota TATKAL --concurrency 200 --total 10000`
- **Expected**: p99 < 2000 ms, throughput > 500 req/s, no 5xx.
- **Pass**: p99 < 2s and zero 5xx.

### TC-201 – High load (100k requests)
- **Command**: same with `--total 100000 --concurrency 500`.
- **Expected**: API keeps answering 202 quickly; Kafka buffers; no OOM.
- **Pass**: process RSS stable, no `OutOfMemoryError`, p99 < 5s.

### TC-202 – Sustained soak (1M requests over 30 min)
- **Steps**: Run load-test in a loop totaling 1M requests.
- **Expected**: No memory leak, no connection leak, Hikari pool not exhausted.
- **Pass**: Hikari `active <= max`, Redis connections stable, JVM heap returns to baseline after GC.

### TC-203 – Cold start under load
- **Steps**: Start app, immediately fire 10k requests.
- **Expected**: No 503; readiness probe passes before traffic.
- **Pass**: all responses non-503 after `/actuator/health` UP.
---

## 3. Thundering herd / cache stampede

### TC-300 – TATKAL flood (oversell check)
- **Command**: `node loadtest/flood-test.mjs --url http://localhost:8080 --train 1 --date 2027-06-15 --coach SL --quota TATKAL --users 20 --concurrency 100 --total 2000`
- **Expected**: confirmed seats <= capacity (20), no stuck PENDING.
- **Pass**: script prints PASS.

### TC-301 – GENERAL flood (optimistic locking)
- **Command**: same with `--quota GENERAL`.
- **Expected**: confirmed <= 100; 409s reflect lost races; no 500.
- **Pass**: confirmed <= capacity.

### TC-302 – Cache stampede on train availability
- **Steps**: Invalidate Redis cache for a hot train; fire 1000 concurrent `GET /api/trains/{id}/availability`.
- **Expected**: single DB query (cache-aside lock); no 1000 DB hits.
- **Pass**: DB query count for that key <= 2.

### TC-303 – Cache stampede on train master data
- **Steps**: Flush Redis; 500 concurrent `GET /api/trains`.
- **Expected**: no duplicate DB loads; latency p99 < 500 ms.
- **Pass**: metrics show cache miss storm absorbed.

---


### TC-304 – Extreme thundering herd: millions of users for the same seat(s)
- **Preconditions**:
  - Fresh partition for `train=1`, `date=<far future>`, `coach=SL`, `quota=TATKAL` with capacity `C` (e.g. 1 or 50).
  - Kafka worker running and draining.
  - Load generator supports millions of distinct user identities (or reuse a smaller set with per-user pacing, but distinct users are preferred to avoid rate-limit false failures).
- **Steps**:
  1. Provision `M` distinct users (`M` can be 1,000,000+ in a distributed run).
  2. Read capacity `C` from `/api/trains/{trainId}/availability`.
  3. Fire `M` concurrent `POST /api/bookings` requests, all with the same `trainId`, `travelDate`, `coachClass`, `quotaType`, and `seats=1`.
  4. For every `202 Accepted` response, poll `GET /api/bookings/{pnr}` until status is no longer `PENDING`.
  5. Re-read availability and inspect DB invariants.
- **Expected**:
  - Fast path remains responsive: accepted requests return `202` quickly; sold-out requests return `400`.
  - No `5xx`, no unhandled exceptions, no thread starvation.
  - Redis atomic Lua decrement prevents oversell even under millions of concurrent requests.
  - Confirmed bookings never exceed `C`.
  - All accepted PNRs eventually reach `CONFIRMED` or `FAILED`; none remain `PENDING` beyond the drain timeout.
  - Inventory counter never becomes negative.
- **Pass**:
  - `confirmed <= C`
  - `unresolved == 0`
  - `redis_counter >= 0`
  - No duplicate `pnr` or `booking_request_id`
  - p99 latency for the accept/sold-out decision remains within the configured SLO (for example < 2s at 1M-user scale).
- **Observability**:
  - Kafka consumer lag and drain rate.
  - Hikari active/idle connections.
  - Redis ops/s and Lua script latency.
  - JVM heap/GC and process RSS.
  - Rate-limit `429` count (should be 0 if distinct users are used; otherwise tune `--users` / `--pacer-rps`).
- **Notes**:
  - At extreme scale, run the load generator from multiple machines or containers so the client is not the bottleneck.
  - Use a far-future date to keep the test off demo partitions.
  - This case specifically validates the invariant `SUM(confirmed seats) <= seats_available_initial` for one hot partition.

---

## 4. Cache penetration

### TC-400 – Non-existent train lookup
- **Steps**: `GET /api/trains/999999` 1000 times.
- **Expected**: 404 each time; DB not hit 1000 times.
- **Pass**: DB query count <= 2.

### TC-401 – Invalid travel date
- **Steps**: availability for date `1900-01-01`, 500 times.
- **Expected**: consistent 404/400; no cache pollution.
- **Pass**: no 5xx, stable latency.

### TC-402 – Random PNR probing
- **Steps**: `GET /api/bookings/XXXXXX` with random PNRs 10k times.
- **Expected**: 404; rate limiter may trigger 429; no DB amplification.
- **Pass**: p99 < 100 ms, DB load low.

---

## 5. System breakability / chaos

### TC-500 – Postgres primary down
- **Steps**: Stop Postgres container during load; observe.
- **Expected**: circuit breaker opens, 503/timeout, graceful degradation; no crash.
- **Pass**: app stays up; recovers when DB returns.

### TC-501 – Redis down
- **Steps**: Stop Redis during load.
- **Expected**: rate limiter / cache fallback; bookings may fail gracefully; no NPE.
- **Pass**: no unhandled exceptions; app recovers.

### TC-502 – Kafka down (TATKAL path)
- **Steps**: Stop Kafka; fire TATKAL bookings.
- **Expected**: API returns 503 or buffers; no data loss when Kafka returns (outbox).
- **Pass**: after Kafka restart, pending bookings drain.

### TC-503 – Slow DB (latency injection)
- **Steps**: Add 2s latency to Postgres; run GENERAL flood.
- **Expected**: timeouts kick in; no thread starvation (bulkhead).
- **Pass**: app responsive to health checks.

### TC-504 – Pod kill under load
- **Steps**: Kill app process mid-load; restart.
- **Expected**: in-flight requests fail; clients retry; idempotency prevents double booking.
- **Pass**: no duplicate `booking_request_id` or PNR.

### TC-505 – Duplicate idempotency key
- **Steps**: Replay same booking request with same `bookingRequestId` twice.
- **Expected**: second returns original result, no second ledger row.
- **Pass**: single row in `booking_records`.

---

## 6. Docker scaling under load

### TC-600 – Single container baseline
- **Steps**: `docker compose up` with 1 app instance; run TC-200.
- **Expected**: baseline throughput X.

### TC-601 – Horizontal scale (2 app instances)
- **Steps**: Scale app to 2; run TC-200.
- **Expected**: throughput ~2X, no session stickiness issues (stateless JWT cookie).
- **Pass**: throughput increases, no 401 spikes.

### TC-602 – Auto-scale trigger
- **Steps**: Ramp load from 0 to 10k req/s; observe HPA/CPU.
- **Expected**: new containers spin up; latency stays < 2s.
- **Pass**: p99 < 2s during scale-out.

### TC-603 – DB connection pool exhaustion
- **Steps**: 10 app instances, pool size 10 each -> 100 connections; Postgres max_connections=100.
- **Expected**: no connection errors; Hikari waits gracefully.
- **Pass**: zero `connection timeout` errors or documented saturation.

### TC-604 – Redis cluster failover
- **Steps**: Failover Redis primary during load.
- **Expected**: brief latency spike, then recovery; no data corruption.
- **Pass**: errors < 1% and recovery < 30s.

---

## 7. Rate limiting & abuse

### TC-700 – Per-user rate limit
- **Steps**: Single user fires 100 req/s.
- **Expected**: 429 after bucket exhausted (5 rps default).
- **Pass**: 429s present, no 5xx.

### TC-701 – Per-IP brute force on login
- **Steps**: 50 failed logins from same IP.
- **Expected**: lockout / 429.
- **Pass**: subsequent attempts blocked.

### TC-702 – Account enumeration prevention
- **Steps**: Login with existing vs non-existing email.
- **Expected**: identical error message and status.
- **Pass**: responses indistinguishable.

---

## 8. Data integrity invariants (always checked)

- **INV-1**: `SUM(confirmed seats)` <= `seats_available_initial` per partition.
- **INV-2**: No duplicate `booking_request_id` or `pnr`.
- **INV-3**: `seats_available >= 0` (DB check constraint).
- **INV-4**: MFA secret never returned in API responses.
- **INV-5**: JWT cookie never readable via JS (`HttpOnly`).

---

## Observability checklist (for every case)

- Capture: p50/p90/p99 latency, throughput, error-rate, Hikari active/idle, JVM heap, Redis ops/s, Kafka lag.
- Store logs (JSON) for post-mortem; correlate by `traceId`.
- Alert thresholds: error rate > 1%, p99 > 2s, pool exhaustion.

---

## Pass/Fail summary template

| Case ID | Date | Env | Result | Notes |
|---|---|---|---|---|
| TC-xxx | | | PASS/FAIL | |

