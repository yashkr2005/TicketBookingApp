-- ============================================================================
-- Tatkal load-test seed data (idempotent)
-- Run against the dev/prod database BEFORE executing loadtest/*.mjs
--   psql -h localhost -U tatkal -d tatkal -f loadtest/seed-dummy-data.sql
-- Password for all seeded users: admin123  (hash reused from V3 seed)
-- ============================================================================

-- 10 synthetic trains
INSERT INTO trains (train_number, name, source, destination, departure_time, arrival_time)
SELECT 'LOAD-' || g,
       'Load Express ' || g,
       CASE WHEN g % 2 = 0 THEN 'Delhi'  ELSE 'Mumbai' END,
       CASE WHEN g % 2 = 0 THEN 'Mumbai' ELSE 'Delhi'  END,
       TIMESTAMP '2027-06-15 10:00:00',
       TIMESTAMP '2027-06-15 18:00:00'
FROM generate_series(1, 10) AS g
ON CONFLICT (train_number) DO NOTHING;

-- Inventory partitions for the load-test travel date
INSERT INTO train_inventory (train_id, travel_date, coach_class, quota_type, seats_available, fare, version)
SELECT t.id, DATE '2027-06-15', 'SL', q.quota, q.cap, 450.00, 0
FROM trains t
CROSS JOIN (VALUES ('GENERAL', 100), ('TATKAL', 20)) AS q(quota, cap)
WHERE t.train_number LIKE 'LOAD-%'
ON CONFLICT (train_id, travel_date, coach_class, quota_type, segment_index) DO NOTHING;

-- 1000 load-test users (role USER, MFA off)
INSERT INTO users (name, email, phone, password, role, mfa_enabled)
SELECT 'Load User ' || g,
       'loaduser' || g || '@tatkal.load',
       '9' || lpad(g::text, 9, '0'),
       '$2a$10$GO8UFwb90u18ZcyxHYkoK.mlLMkzV6EziuUuoaKHBVUkDCZUFQYlK',
       'USER',
       FALSE
FROM generate_series(1, 1000) AS g
ON CONFLICT (email) DO NOTHING;

-- Sanity counts
SELECT 'trains'        AS entity, count(*) FROM trains        WHERE train_number LIKE 'LOAD-%'
UNION ALL
SELECT 'inventory',      count(*) FROM train_inventory ti JOIN trains t ON t.id=ti.train_id WHERE t.train_number LIKE 'LOAD-%'
UNION ALL
SELECT 'users',          count(*) FROM users WHERE email LIKE '%@tatkal.load';