CREATE TABLE schedule_extra_slots (
    id UUID NOT NULL PRIMARY KEY,
    barber_schedule_id UUID NOT NULL REFERENCES barber_schedules(id),
    slot_date_time TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_schedule_extra_slot UNIQUE (barber_schedule_id, slot_date_time),
    CONSTRAINT ck_schedule_extra_slot_minute CHECK (date_trunc('minute', slot_date_time) = slot_date_time)
);
