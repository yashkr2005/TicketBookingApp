-- =========================================================================
-- V1: Core schema (3rd Normal Form)
--
-- Inventory is strictly PARTITIONED by (train_id, travel_date, coach_class,
-- quota_type). There is no global "available seats" counter per train, so
-- General and Tatkal quotas for the same train never contend on one row.
-- =========================================================================

-- ---------- Users (auth + ownership of bookings) ----------
CREATE TABLE users (
    id         BIGSERIAL PRIMARY KEY,
    name       VARCHAR(100) NOT NULL,
    email      VARCHAR(150) NOT NULL UNIQUE,
    phone      VARCHAR(15),
    password   VARCHAR(255) NOT NULL,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ---------- Static master data (heavily cached in Redis, cache-aside) ----------
CREATE TABLE trains (
    id             BIGSERIAL PRIMARY KEY,
    train_number   VARCHAR(20)  NOT NULL UNIQUE,
    name           VARCHAR(120) NOT NULL,
    source         VARCHAR(60)  NOT NULL,
    destination    VARCHAR(60)  NOT NULL,
    departure_time TIMESTAMP    NOT NULL,
    arrival_time   TIMESTAMP    NOT NULL
);

CREATE INDEX idx_trains_route ON trains (source, destination);

-- ---------- Partitioned seat quotas ----------
-- One row per (train, date, coach class, quota). The version column backs
-- JPA optimistic locking (@Version) for the synchronous General path.
CREATE TABLE train_inventory (
    id              BIGSERIAL PRIMARY KEY,
    train_id        BIGINT       NOT NULL REFERENCES trains (id),
    travel_date     DATE         NOT NULL,
    coach_class     VARCHAR(5)   NOT NULL,
    quota_type      VARCHAR(20)  NOT NULL,
    seats_available INT          NOT NULL,
    fare            NUMERIC(10,2) NOT NULL,
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_inventory_partition UNIQUE (train_id, travel_date, coach_class, quota_type),
    CONSTRAINT chk_seats_available CHECK (seats_available >= 0)
);

CREATE INDEX idx_inventory_lookup ON train_inventory (train_id, travel_date);

-- ---------- Immutable booking ledger (successful / failed / waitlisted) ----------
-- booking_request_id is the IDEMPOTENCY KEY: a Kafka message redelivered after a
-- node crash can never create a second ledger row.
CREATE TABLE booking_records (
    id                 BIGSERIAL PRIMARY KEY,
    pnr                VARCHAR(20)  NOT NULL UNIQUE,
    booking_request_id VARCHAR(36)  NOT NULL UNIQUE,
    user_id            BIGINT       NOT NULL REFERENCES users (id),
    train_id           BIGINT       NOT NULL REFERENCES trains (id),
    inventory_id       BIGINT       REFERENCES train_inventory (id),
    travel_date        DATE         NOT NULL,
    coach_class        VARCHAR(5)   NOT NULL,
    quota_type         VARCHAR(20)  NOT NULL,
    seats              INT          NOT NULL,
    fare               NUMERIC(10,2),
    status             VARCHAR(20)  NOT NULL,
    failure_reason     VARCHAR(255),
    created_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_bookings_user ON booking_records (user_id);

-- ---------- Seed: static train master data ----------
INSERT INTO trains (train_number, name, source, destination, departure_time, arrival_time) VALUES
    ('12951', 'Mumbai Rajdhani Express',    'Mumbai',  'Delhi',  '2026-01-01 16:35:00', '2026-01-02 08:35:00'),
    ('12002', 'Bhopal Shatabdi Express',    'Delhi',   'Bhopal', '2026-01-01 06:00:00', '2026-01-01 13:30:00'),
    ('12621', 'Tamil Nadu Express',         'Delhi',   'Chennai','2026-01-01 22:30:00', '2026-01-03 12:30:00'),
    ('22222', 'Hazrat Nizamuddin Rajdhani', 'Delhi',   'Mumbai', '2026-01-01 16:55:00', '2026-01-02 08:35:00');
