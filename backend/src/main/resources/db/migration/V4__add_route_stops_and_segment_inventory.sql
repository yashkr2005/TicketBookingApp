-- =========================================================================
-- V4: Route/stops model + segment-aware inventory (partial-journey support)
-- =========================================================================

-- Train stops (ordered route). Consecutive stops form a segment.
CREATE TABLE train_stops (
    id            BIGSERIAL PRIMARY KEY,
    train_id      BIGINT       NOT NULL REFERENCES trains (id) ON DELETE CASCADE,
    station_id    BIGINT       NOT NULL REFERENCES stations (id),
    stop_sequence INT          NOT NULL,
    arrival_time  TIMESTAMP,
    departure_time TIMESTAMP,
    distance_km   INT,
    CONSTRAINT uq_train_stop_sequence UNIQUE (train_id, stop_sequence)
);
CREATE INDEX idx_train_stops_train ON train_stops (train_id, stop_sequence);

-- Segment-aware inventory: one row per (train, date, coach, quota, segment).
ALTER TABLE train_inventory
    ADD COLUMN segment_index INT NOT NULL DEFAULT 0;

-- Replace the old unique constraint with the segment-aware one.
ALTER TABLE train_inventory DROP CONSTRAINT IF EXISTS uq_inventory_partition;
ALTER TABLE train_inventory
    ADD CONSTRAINT uq_inventory_partition
    UNIQUE (train_id, travel_date, coach_class, quota_type, segment_index);

-- Boarding/alighting (partial journey) on the booking ledger.
ALTER TABLE booking_records
    ADD COLUMN boarding_station   VARCHAR(10),
    ADD COLUMN alighting_station  VARCHAR(10);
