-- =========================================================================
-- V2: Fix coach_class length + add stations + seed dummy data (100k trains)
-- =========================================================================

-- Fix: coach_class was VARCHAR(5) but 'THREE_A' needs 7 chars
ALTER TABLE train_inventory ALTER COLUMN coach_class TYPE VARCHAR(10);
ALTER TABLE booking_records ALTER COLUMN coach_class TYPE VARCHAR(10);

-- Stations reference table
CREATE TABLE stations (
    id         BIGSERIAL PRIMARY KEY,
    code       VARCHAR(10)  NOT NULL UNIQUE,
    name       VARCHAR(120) NOT NULL,
    city       VARCHAR(80)  NOT NULL,
    state      VARCHAR(80)
);

CREATE INDEX idx_stations_city ON stations (city);

INSERT INTO stations (code, name, city, state) VALUES
    ('MUM', 'Mumbai Central', 'Mumbai', 'Maharashtra'),
    ('BCT', 'Mumbai Central', 'Mumbai', 'Maharashtra'),
    ('DEL', 'New Delhi', 'Delhi', 'Delhi'),
    ('NDLS', 'New Delhi', 'Delhi', 'Delhi'),
    ('BOM', 'Mumbai CSMT', 'Mumbai', 'Maharashtra'),
    ('HWH', 'Howrah Junction', 'Kolkata', 'West Bengal'),
    ('HYB', 'Hyderabad Deccan', 'Hyderabad', 'Telangana'),
    ('SBC', 'Bangalore City', 'Bengaluru', 'Karnataka'),
    ('MAS', 'Chennai Central', 'Chennai', 'Tamil Nadu'),
    ('PUNE', 'Pune Junction', 'Pune', 'Maharashtra'),
    ('ADI', 'Ahmedabad Junction', 'Ahmedabad', 'Gujarat'),
    ('JP', 'Jaipur Junction', 'Jaipur', 'Rajasthan'),
    ('LKO', 'Lucknow Charbagh', 'Lucknow', 'Uttar Pradesh'),
    ('CNB', 'Kanpur Central', 'Kanpur', 'Uttar Pradesh'),
    ('AGA', 'Agra Fort', 'Agra', 'Uttar Pradesh'),
    ('BSB', 'Varanasi Junction', 'Varanasi', 'Uttar Pradesh'),
    ('PNBE', 'Patna Junction', 'Patna', 'Bihar'),
    ('RNC', 'Ranchi Junction', 'Ranchi', 'Jharkhand'),
    ('BBS', 'Bhubaneswar', 'Bhubaneswar', 'Odisha'),
    ('GKP', 'Gorakhpur Junction', 'Gorakhpur', 'Uttar Pradesh'),
    ('NZM', 'Delhi Hazrat Nizamuddin', 'Delhi', 'Delhi'),
    ('BDTS', 'Bandra Terminus', 'Mumbai', 'Maharashtra'),
    ('MMCT', 'Mumbai Central', 'Mumbai', 'Maharashtra'),
    ('ST', 'Surat', 'Surat', 'Gujarat'),
    ('RTM', 'Ratlam Junction', 'Ratlam', 'Madhya Pradesh'),
    ('BPL', 'Bhopal Junction', 'Bhopal', 'Madhya Pradesh'),
    ('JHS', 'Jhansi Junction', 'Jhansi', 'Uttar Pradesh'),
    ('KGP', 'Kharagpur Junction', 'Kharagpur', 'West Bengal'),
    ('ANVT', 'Anand Vihar Terminal', 'Delhi', 'Delhi');

-- Seed 100,000 trains across major routes with various dates and timings
DO $$
DECLARE
    route_pairs text[][] := ARRAY[
        ARRAY['Mumbai', 'Delhi'], ARRAY['Delhi', 'Mumbai'],
        ARRAY['Delhi', 'Kolkata'], ARRAY['Kolkata', 'Delhi'],
        ARRAY['Mumbai', 'Kolkata'], ARRAY['Kolkata', 'Mumbai'],
        ARRAY['Delhi', 'Chennai'], ARRAY['Chennai', 'Delhi'],
        ARRAY['Mumbai', 'Chennai'], ARRAY['Chennai', 'Mumbai'],
        ARRAY['Delhi', 'Bengaluru'], ARRAY['Bengaluru', 'Delhi'],
        ARRAY['Mumbai', 'Bengaluru'], ARRAY['Bengaluru', 'Mumbai'],
        ARRAY['Delhi', 'Hyderabad'], ARRAY['Hyderabad', 'Delhi'],
        ARRAY['Mumbai', 'Pune'], ARRAY['Pune', 'Mumbai'],
        ARRAY['Delhi', 'Jaipur'], ARRAY['Jaipur', 'Delhi'],
        ARRAY['Delhi', 'Lucknow'], ARRAY['Lucknow', 'Delhi'],
        ARRAY['Delhi', 'Varanasi'], ARRAY['Varanasi', 'Delhi'],
        ARRAY['Mumbai', 'Ahmedabad'], ARRAY['Ahmedabad', 'Mumbai'],
        ARRAY['Delhi', 'Patna'], ARRAY['Patna', 'Delhi'],
        ARRAY['Kolkata', 'Chennai'], ARRAY['Chennai', 'Kolkata'],
        ARRAY['Mumbai', 'Hyderabad'], ARRAY['Hyderabad', 'Mumbai'],
        ARRAY['Delhi', 'Bhopal'], ARRAY['Bhopal', 'Delhi'],
        ARRAY['Mumbai', 'Surat'], ARRAY['Surat', 'Mumbai'],
        ARRAY['Kolkata', 'Bhubaneswar'], ARRAY['Bhubaneswar', 'Kolkata'],
        ARRAY['Delhi', 'Ranchi'], ARRAY['Ranchi', 'Delhi'],
        ARRAY['Mumbai', 'Nagpur'], ARRAY['Nagpur', 'Mumbai'],
        ARRAY['Delhi', 'Indore'], ARRAY['Indore', 'Delhi'],
        ARRAY['Kolkata', 'Guwahati'], ARRAY['Guwahati', 'Kolkata'],
        ARRAY['Mumbai', 'Goa'], ARRAY['Goa', 'Mumbai']
    ];
    train_names text[] := ARRAY[
        'Express', 'Superfast', 'Mail', 'Rajdhani', 'Shatabdi', 'Duronto',
        'Intercity', 'Jan Shatabdi', 'Humsafar', 'Tejas', 'Vande Bharat',
        'Gatimaan', 'Double Decker', 'Uday', 'Antyodaya', 'Kisan Rail'
    ];
    i int := 0;
    base_num int := 10000000;
    route_idx int;
    name_idx int;
    dep_hour int;
    dep_min int;
    arr_hour int;
    arr_min int;
    train_no text;
    t_name text;
    src text;
    dst text;
    dep_time timestamp;
    arr_time timestamp;
BEGIN
    FOR i IN 1..100000 LOOP
        route_idx := 1 + (i % array_length(route_pairs, 1));
        name_idx := 1 + (i % array_length(train_names, 1));
        src := route_pairs[route_idx][1];
        dst := route_pairs[route_idx][2];
        dep_hour := 6 + (i % 18);
        dep_min := (i * 7) % 60;
        arr_hour := (dep_hour + 8 + (i % 10)) % 24;
        arr_min := (dep_min + 30) % 60;
        train_no := to_char(base_num + i, 'FM9' || lpad('9', 8, '0'));
        t_name := train_names[name_idx] || ' ' || (1000 + i);
        dep_time := ('2026-10-01'::date + (i % 60) * interval '1 day') + 
                     (dep_hour || ':' || lpad(dep_min::text, 2, '0') || ':00')::time;
        arr_time := dep_time + (10 + (i % 15)) * interval '1 hour';
        
        INSERT INTO trains (train_number, name, source, destination, departure_time, arrival_time)
        VALUES (train_no, t_name, src, dst, dep_time, arr_time);
    END LOOP;
END $$;

-- Seed inventory partitions for a searchable subset (first 2000 trains × 30 dates × 4 coaches × 2 quotas)
DO $$
DECLARE
    t_id bigint;
    d date;
    c text;
    q text;
    seats int;
    fare numeric(10,2);
BEGIN
    FOR t_id IN SELECT id FROM trains ORDER BY id LIMIT 2000 LOOP
        FOR d IN SELECT generate_series('2026-10-01'::date, '2026-10-31'::date, interval '1 day') LOOP
            FOR c IN SELECT unnest(ARRAY['SL', 'THREE_A', 'TWO_A', 'ONE_A']) LOOP
                FOR q IN SELECT unnest(ARRAY['GENERAL', 'TATKAL']) LOOP
                    seats := CASE WHEN q = 'TATKAL' THEN 50 ELSE 200 END;
                    fare := CASE c
                        WHEN 'SL' THEN 550.00
                        WHEN 'THREE_A' THEN 1450.00
                        WHEN 'TWO_A' THEN 2100.00
                        WHEN 'ONE_A' THEN 3500.00
                        ELSE 550.00
                    END * CASE WHEN q = 'TATKAL' THEN 1.3 ELSE 1.0 END;
                    
                    INSERT INTO train_inventory (train_id, travel_date, coach_class, quota_type, seats_available, fare)
                    VALUES (t_id, d, c, q, seats, round(fare::numeric, 2));
                END LOOP;
            END LOOP;
        END LOOP;
    END LOOP;
END $$;
