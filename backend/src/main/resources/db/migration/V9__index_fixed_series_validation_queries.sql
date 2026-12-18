CREATE INDEX ix_appointments_barber_fixed_datetime
    ON appointments (barber_id, appointment_date_time)
    WHERE fixed_appointment_series_id IS NOT NULL;

CREATE INDEX ix_schedule_blocks_schedule_start
    ON schedule_blocks (barber_schedule_id, start_date_time);
