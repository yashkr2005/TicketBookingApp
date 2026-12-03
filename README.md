# Enterprise Tatkal Booking System

A highly scalable train ticket booking platform built to survive the Tatkal
flash-sale thundering herd while smoothly handling everyday General traffic.
The architecture splits traffic into two paths with the **Strategy Pattern**:

```
                       ┌────────────────────────────────────────────────┐
   Client ──► API ──►  │  BookingRoutingService (Facade)                │
                       └───────────────┬────────────────────────────────┘
                    quota=GENERAL      │        quota=TATKAL
        ┌──────────────────────────┐   │   ┌──────────────────────────────────────┐
        │ Path A: SYNCHRONOUS      │   │   │ Path B: ASYNCHRONOUS "FAST/SLOW"     │
        │                          │   │   │                                      │
        │ Controller → @Transactional│  │   │ FAST (~5ms):                         │
        │ PostgreSQL row with      │   │   │  Token Bucket (Redisson RRateLimiter)│
        │ @Version OPTIMISTIC      │   │   │  → Redis atomic seat counter (DECR)  │
        │ LOCKING → 200 / 409      │   │   │  → publish to Kafka                  │
        └──────────────────────────┘   │   │  → 202 Accepted                      │
                                       │   │                                      │
                                       │   │ SLOW (DB-protected):                 │
                                       │   │  Kafka workers drain at safe rate    │
                                       │   │  → idempotent PostgreSQL txn         │
                                       │   │  → booking-events → SMS/WebSocket    │
                                       │   │  → failures → DLQ (.DLT topic)       │
                                       │   └──────────────────────────────────────┘
```

## Tech Stack

| Concern            | Technology |
|--------------------|------------|
| Language           | **Java 21** (virtual threads for massive concurrency) |
| Framework          | Spring Boot 3.2 (Web, Data JPA, Validation, Kafka, Data Redis, Security) |
| Database           | PostgreSQL 15 (ACID ledger, Flyway migrations) |
| Cache / Locks      | Redis 7 + **Redisson** (token bucket, distributed locks, atomic counters) |
| Broker             | Apache Kafka 3.7 (KRaft, DLQ via DeadLetterPublishingRecoverer) |
| Pooling            | HikariCP (strictly limited sizes - pool × pods << RDS max_connections) |
| Frontend           | React 18 + Vite, React Router 6, Axios, Zustand |
| Deployment target  | AWS: ECS Fargate, RDS, ElastiCache, MSK, ALB + WAF |

## Project Structure

```
.
├── backend/                              # Spring Boot (package-by-feature)
│   └── src/main/java/com/tatkal/booking/
│       ├── TatkalApplication.java
│       ├── common/                       # config, exception, filter, utils
│       │   ├── config/                   # Security, Kafka (DLQ), Redis
│       │   ├── exception/                # GlobalExceptionHandler, ApiError
│       │   ├── filter/                   # JWT filter, Token-bucket rate limiter
│       │   └── utils/                    # JwtUtil, PnrUtils, SecurityUtils
│       ├── user/                         # register / login / profile
│       ├── inventory/                    # trains + partitioned quotas
│       │   ├── entity/                   # Train, TrainInventory (@Version), enums
│       │   ├── repository/               # Spring Data JPA
│       │   ├── service/                  # Catalog cache-aside, SeatCounterService
│       │   └── controller/
│       └── booking/                      # core transaction engine
│           ├── controller/               # BookingController
│           ├── service/                  # BookingRoutingService (Facade), BookingStrategy
│           │   └── impl/                 # GeneralBookingStrategy, TatkalBookingStrategy
│           ├── repository/               # BookingRepository (idempotency lookups)
│           ├── entity/                   # BookingRecord ledger
│           └── dto/                      # BookingRequestDto, BookingResponseDto
│   ├── src/main/resources/
│   │   ├── application.yml               # virtual threads, quotas, topics
│   │   ├── application-dev.yml           # localhost + HikariCP tuning
│   │   ├── application-prod.yml          # env-var driven (AWS)
│   │   └── db/migration/                 # Flyway V1 (3NF schema)
│   ├── pom.xml
│   └── Dockerfile                        # multi-stage (Temurin 21)
├── frontend/                             # React (Vite)
│   └── src/
│       ├── assets/  components/  pages/  hooks/  services/  store/  utils/
│   ├── package.json
│   └── Dockerfile                        # multi-stage (node → nginx)
├── loadtest/load-test.mjs                # concurrency harness (Days 7/14/21)
├── docker-compose.yml                    # Postgres + Redis + Kafka + API + workers
└── README.md
```

## Database Design (3NF, partitioned)

Inventory is **partitioned by `(train_id, travel_date, coach_class, quota_type)`** —
there is no global "seats left" counter per train, so General and Tatkal quotas
never contend on the same row.

| Table             | Role |
|-------------------|------|
| `trains`          | Static master data, heavily cached (Cache-Aside) |
| `train_inventory` | One row per partition; `version` column backs optimistic locking |
| `booking_records` | Immutable ledger of every CONFIRMED / FAILED / WAITLISTED booking; `booking_request_id` is the idempotency key |

## Quick Start

```bash
docker compose up --build
```

| Service  | URL |
|----------|-----|
| Frontend | http://localhost:3000 |
| API      | http://localhost:8080 |
| Postgres | localhost:5432 (tatkal/tatkal) |
| Redis    | localhost:6379 |
| Kafka    | localhost:9094 (host) / kafka:9092 (in-network) |

Scale the slow-path workers independently of the API:

```bash
docker compose up -d --scale worker=3
```

## API

### Auth
| Method | Endpoint             | Auth | Description |
|--------|----------------------|------|-------------|
| POST   | `/api/auth/register` | –    | Register → JWT |
| POST   | `/api/auth/login`    | –    | Login → JWT |
| GET    | `/api/users/me`      | ✔    | Profile |

### Inventory
| Method | Endpoint                              | Description |
|--------|---------------------------------------|-------------|
| GET    | `/api/trains?source=&destination=`    | Cached catalog search (Cache-Aside) |
| GET    | `/api/trains/{id}`                    | Train details |
| GET    | `/api/trains/{id}/availability?date=` | All coach/quota partitions (Tatkal from Redis, General from DB) |

### Booking
| Method | Endpoint             | Description |
|--------|----------------------|-------------|
| POST   | `/api/bookings`      | **Routing facade**: `quotaType=GENERAL` → sync 200/409; `quotaType=TATKAL` → **202 Accepted** (`accepted:true`), confirmed asynchronously |
| GET    | `/api/bookings/{pnr}`| Status poll (frontend polls while PENDING) |
| GET    | `/api/bookings`      | My bookings |

Example Tatkal request:

```json
POST /api/bookings
Authorization: Bearer <jwt>
{
  "trainId": 1,
  "travelDate": "2026-11-01",
  "coachClass": "SL",
  "quotaType": "TATKAL",
  "seats": 2
}
→ 202 { "pnr": "4839201746", "status": "PENDING", "accepted": true, ... }
```

## Concurrency & Reliability Guarantees

- **General (sync):** JPA `@Version` optimistic locking on the inventory row; a lost
  race throws `OptimisticLockingFailureException` → **HTTP 409** (client retries).
- **Tatkal (async):** Redisson token bucket (5 req/sec per identity) rejects floods at
  the edge; the atomic `DECR` counter sells out in Redis without touching PostgreSQL;
  Kafka buffers the burst; workers drain safely.
- **Idempotency:** the consumer checks `booking_request_id` (DB unique constraint), so
  a redelivered message after a node crash never double-books.
- **DLQ:** unhandled worker exceptions are retried 3× (1s back-off), then published to
  `tatkal-bookings.DLT` for manual triage.
- **Cache stampede:** per-key Redisson locks + double-checked caching in `TrainCatalogService`.
- **HikariCP:** pool capped at 10 (dev) / 20 (prod default) per pod — virtual threads
  provide concurrency, NOT fat connection pools.

## Load Testing (blueprint Days 7 / 14 / 21)

```bash
# 1. Login to get a JWT
curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"you@example.com","password":"secret"}'

# 2. Flood the sync path (General) — watch PostgreSQL behavior
node loadtest/load-test.mjs --token <JWT> --quota GENERAL --concurrency 200 --total 5000

# 3. Simulate the thundering herd (Tatkal): API answers 202 instantly, Kafka buffers
node loadtest/load-test.mjs --token <JWT> --quota TATKAL --concurrency 500 --total 10000
```

## 30-Day Roadmap Mapping

| Phase | Days | Status in this codebase |
|-------|------|-------------------------|
| Foundation (Spring Boot, JPA, HikariCP, optimistic locking, baseline test) | 1–7 | ✅ Entities, migrations, strategies, load harness |
| Redis protection (token bucket, cache-aside, Redisson locks, atomic counters) | 8–14 | ✅ `RateLimitingFilter`, `TrainCatalogService`, `SeatCounterService` |
| Async decoupling (Kafka topic, producer/consumer, idempotency, DLQ, facade) | 15–21 | ✅ `TatkalBookingStrategy`, `KafkaConsumerService`, `KafkaConfig` |
| Cloud deployment (RDS, ElastiCache, MSK, ECS Fargate, ALB, WAF, autoscaling, sharding) | 22–30 | 🔜 AWS provisioning — `application-prod.yml` is env-var ready |

## Profiles & Runtime Flags

- `dev` (default): localhost infra, virtual threads on, HikariCP max pool = 10.
- `prod`: injected via `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`,
  `KAFKA_BOOTSTRAP_SERVERS`, `JWT_SECRET`, `HIKARI_MAX_POOL_SIZE`, `RATE_LIMIT_PER_SECOND`.
- `APP_WORKER_ENABLED=false` disables the Kafka listener on API pods so the API and
  worker tiers scale independently (see `docker-compose.yml`).

