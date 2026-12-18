ALTER TABLE weekly_schedule
    ADD COLUMN configuration_mode VARCHAR(16) NOT NULL DEFAULT 'AUTO',
    ADD COLUMN default_duration_minutes INTEGER NOT NULL DEFAULT 30;

UPDATE weekly_schedule
SET configuration_mode = 'MANUAL',
    default_duration_minutes = CASE WHEN day_of_week = 'MONDAY' THEN 40 ELSE 30 END;

ALTER TABLE weekly_schedule
    ADD CONSTRAINT ck_weekly_schedule_configuration_mode
        CHECK (configuration_mode IN ('AUTO', 'MANUAL')),
    ADD CONSTRAINT ck_weekly_schedule_default_duration_positive
        CHECK (default_duration_minutes > 0);

CREATE TABLE weekly_schedule_slots (
    id UUID NOT NULL PRIMARY KEY DEFAULT gen_random_uuid(),
    weekly_schedule_id UUID NOT NULL REFERENCES weekly_schedule(id) ON DELETE CASCADE,
    slot_time TIME(0) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_weekly_schedule_slot UNIQUE (weekly_schedule_id, slot_time),
    CONSTRAINT ck_weekly_schedule_slot_minute CHECK (EXTRACT(SECOND FROM slot_time) = 0)
);

WITH schedule_data AS (
    SELECT id,
           start_time,
           end_time,
           break_start_time,
           break_end_time,
           CASE WHEN day_of_week = 'MONDAY' THEN 40 ELSE 30 END AS step_minutes,
           break_start_time IS NOT NULL
               AND break_end_time IS NOT NULL
               AND break_start_time < break_end_time
               AND break_start_time >= start_time
               AND break_end_time <= end_time AS has_valid_break
    FROM weekly_schedule
    WHERE start_time IS NOT NULL AND end_time IS NOT NULL AND start_time <= end_time
), legacy_slots AS (
    SELECT id AS weekly_schedule_id, generated.slot_time::TIME(0) AS slot_time
    FROM schedule_data
    CROSS JOIN LATERAL generate_series(
        DATE '2000-01-03' + start_time,
        CASE WHEN has_valid_break
             THEN DATE '2000-01-03' + break_start_time - INTERVAL '1 minute'
             ELSE DATE '2000-01-03' + end_time
        END,
        make_interval(mins => step_minutes)
    ) AS generated(slot_time)
    UNION ALL
    SELECT id AS weekly_schedule_id, generated.slot_time::TIME(0) AS slot_time
    FROM schedule_data
    CROSS JOIN LATERAL generate_series(
        DATE '2000-01-03' + break_end_time,
        DATE '2000-01-03' + end_time,
        make_interval(mins => step_minutes)
    ) AS generated(slot_time)
    WHERE has_valid_break
)
INSERT INTO weekly_schedule_slots (weekly_schedule_id, slot_time)
SELECT DISTINCT weekly_schedule_id, slot_time
FROM legacy_slots;

ALTER TABLE appointments
    ADD COLUMN reserved_duration_minutes INTEGER DEFAULT 30;

UPDATE appointments
SET reserved_duration_minutes = CASE
    WHEN EXTRACT(ISODOW FROM appointment_date_time) = 1 THEN 40
    ELSE 30
END;

ALTER TABLE appointments
    ALTER COLUMN reserved_duration_minutes SET NOT NULL,
    ADD CONSTRAINT ck_appointments_reserved_duration_positive
        CHECK (reserved_duration_minutes > 0);

ALTER TABLE schedule_extra_slots
    ADD COLUMN duration_minutes INTEGER DEFAULT 30;

UPDATE schedule_extra_slots
SET duration_minutes = CASE
    WHEN EXTRACT(ISODOW FROM slot_date_time) = 1 THEN 40
    ELSE 30
END;

ALTER TABLE schedule_extra_slots
    ALTER COLUMN duration_minutes SET NOT NULL,
    ADD CONSTRAINT ck_schedule_extra_slot_duration_positive
        CHECK (duration_minutes > 0);

ALTER TABLE schedule_blocks
    ADD COLUMN origin VARCHAR(24) NOT NULL DEFAULT 'GENERAL',
    ADD CONSTRAINT ck_schedule_blocks_origin
        CHECK (origin IN ('GENERAL', 'DATE_ADJUSTMENT'));
