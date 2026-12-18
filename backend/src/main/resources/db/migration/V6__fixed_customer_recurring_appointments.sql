ALTER TABLE services
    ADD CONSTRAINT uq_services_id_barbershop UNIQUE (id, barbershop_id);

CREATE TABLE fixed_appointment_series (
    id UUID NOT NULL,
    barbershop_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    barber_id UUID NOT NULL,
    recurrence VARCHAR(16) NOT NULL,
    day_of_week VARCHAR(16),
    day_of_month INTEGER,
    appointment_time TIME NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE,
    status VARCHAR(16) NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT fixed_appointment_series_pkey PRIMARY KEY (id),
    CONSTRAINT uq_fixed_appointment_series_shop UNIQUE (id, barbershop_id),
    CONSTRAINT uq_fixed_appointment_series_appointment_scope UNIQUE (id, customer_id, barber_id),
    CONSTRAINT ck_fixed_appointment_series_recurrence CHECK (
        (recurrence = 'WEEKLY' AND day_of_week IN (
            'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'
        ) AND day_of_month IS NULL)
        OR (recurrence = 'MONTHLY' AND day_of_week IS NULL AND day_of_month BETWEEN 1 AND 31)
    ),
    CONSTRAINT ck_fixed_appointment_series_status CHECK (status IN ('ACTIVE', 'PAUSED', 'ENDED')),
    CONSTRAINT ck_fixed_appointment_series_dates CHECK (end_date IS NULL OR end_date >= start_date),
    CONSTRAINT fk_fixed_appointment_series_shop
        FOREIGN KEY (barbershop_id) REFERENCES barbershops (id),
    CONSTRAINT fk_fixed_appointment_series_customer_shop
        FOREIGN KEY (customer_id, barbershop_id) REFERENCES customers (id, barbershop_id),
    CONSTRAINT fk_fixed_appointment_series_barber_shop
        FOREIGN KEY (barber_id, barbershop_id) REFERENCES barbers (id, barbershop_id)
);

CREATE INDEX ix_fixed_appointment_series_barber_status
    ON fixed_appointment_series (barber_id, status, start_date, end_date);
CREATE INDEX ix_fixed_appointment_series_customer
    ON fixed_appointment_series (customer_id, status);

CREATE TABLE fixed_appointment_series_services (
    series_id UUID NOT NULL,
    service_id UUID NOT NULL,
    barbershop_id UUID NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT fixed_appointment_series_services_pkey PRIMARY KEY (series_id, service_id),
    CONSTRAINT fk_fixed_appointment_series_services_series
        FOREIGN KEY (series_id, barbershop_id)
        REFERENCES fixed_appointment_series (id, barbershop_id) ON DELETE CASCADE,
    CONSTRAINT fk_fixed_appointment_series_services_service_shop
        FOREIGN KEY (service_id, barbershop_id)
        REFERENCES services (id, barbershop_id)
);

CREATE TABLE fixed_appointment_series_active_windows (
    id UUID NOT NULL,
    series_id UUID NOT NULL,
    starts_on DATE NOT NULL,
    ends_on DATE,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT fixed_appointment_series_active_windows_pkey PRIMARY KEY (id),
    CONSTRAINT uq_fixed_appointment_series_active_window UNIQUE (series_id, starts_on),
    CONSTRAINT ck_fixed_appointment_series_active_window_dates
        CHECK (ends_on IS NULL OR ends_on >= starts_on),
    CONSTRAINT fk_fixed_appointment_series_active_windows_series
        FOREIGN KEY (series_id) REFERENCES fixed_appointment_series (id) ON DELETE CASCADE
);

CREATE INDEX ix_fixed_appointment_series_active_windows_range
    ON fixed_appointment_series_active_windows (series_id, starts_on, ends_on);

CREATE TABLE fixed_appointment_occurrence_exceptions (
    id UUID NOT NULL,
    series_id UUID NOT NULL,
    original_occurrence_date DATE NOT NULL,
    exception_type VARCHAR(16) NOT NULL,
    replacement_date_time TIMESTAMP,
    appointment_id UUID,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT fixed_appointment_occurrence_exceptions_pkey PRIMARY KEY (id),
    CONSTRAINT uq_fixed_appointment_occurrence_exception UNIQUE (series_id, original_occurrence_date),
    CONSTRAINT ck_fixed_appointment_occurrence_exception_type CHECK (
        (exception_type = 'SKIPPED' AND replacement_date_time IS NULL)
        OR (exception_type = 'OVERRIDE' AND replacement_date_time IS NOT NULL)
    ),
    CONSTRAINT fk_fixed_appointment_occurrence_exceptions_series
        FOREIGN KEY (series_id) REFERENCES fixed_appointment_series (id) ON DELETE CASCADE,
    CONSTRAINT fk_fixed_appointment_occurrence_exceptions_appointment
        FOREIGN KEY (appointment_id) REFERENCES appointments (id)
);

CREATE INDEX ix_fixed_appointment_occurrence_exceptions_date
    ON fixed_appointment_occurrence_exceptions (series_id, original_occurrence_date);

CREATE TABLE fixed_appointment_series_rule_history (
    id UUID NOT NULL,
    series_id UUID NOT NULL,
    revision BIGINT NOT NULL,
    effective_from DATE NOT NULL,
    previous_rule JSONB NOT NULL,
    next_rule JSONB NOT NULL,
    changed_at TIMESTAMP NOT NULL,
    CONSTRAINT fixed_appointment_series_rule_history_pkey PRIMARY KEY (id),
    CONSTRAINT uq_fixed_appointment_series_rule_history UNIQUE (series_id, revision),
    CONSTRAINT fk_fixed_appointment_series_rule_history_series
        FOREIGN KEY (series_id) REFERENCES fixed_appointment_series (id) ON DELETE CASCADE
);

ALTER TABLE appointments
    ADD COLUMN fixed_appointment_series_id UUID,
    ADD COLUMN fixed_original_occurrence_date DATE,
    ADD CONSTRAINT ck_appointments_fixed_series_identity CHECK (
        (fixed_appointment_series_id IS NULL AND fixed_original_occurrence_date IS NULL)
        OR (fixed_appointment_series_id IS NOT NULL AND fixed_original_occurrence_date IS NOT NULL)
    ),
    ADD CONSTRAINT uq_appointments_fixed_occurrence
        UNIQUE (fixed_appointment_series_id, fixed_original_occurrence_date),
    ADD CONSTRAINT fk_appointments_fixed_series_scope
        FOREIGN KEY (fixed_appointment_series_id, customer_id, barber_id)
        REFERENCES fixed_appointment_series (id, customer_id, barber_id);

CREATE INDEX ix_appointments_fixed_series
    ON appointments (fixed_appointment_series_id, fixed_original_occurrence_date)
    WHERE fixed_appointment_series_id IS NOT NULL;
