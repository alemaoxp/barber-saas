ALTER TABLE customers
    ADD CONSTRAINT uq_customers_id_barbershop UNIQUE (id, barbershop_id);

ALTER TABLE barbers
    ADD CONSTRAINT uq_barbers_id_barbershop UNIQUE (id, barbershop_id);

ALTER TABLE appointments
    ADD CONSTRAINT uq_appointments_access_scope UNIQUE (id, customer_id, barber_id);

ALTER TABLE admin_users
    ADD CONSTRAINT uq_admin_users_id_barbershop UNIQUE (id, barbershop_id);

CREATE TABLE customer_access_sessions (
    id UUID NOT NULL,
    barbershop_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    last_used_at TIMESTAMP NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    absolute_expires_at TIMESTAMP NOT NULL,
    revoked_at TIMESTAMP,
    CONSTRAINT customer_access_sessions_pkey PRIMARY KEY (id),
    CONSTRAINT uq_customer_access_sessions_token_hash UNIQUE (token_hash),
    CONSTRAINT uq_customer_access_sessions_id_customer UNIQUE (id, customer_id),
    CONSTRAINT uq_customer_access_sessions_scope UNIQUE (id, customer_id, barbershop_id),
    CONSTRAINT ck_customer_access_sessions_expiry CHECK (
        created_at < expires_at AND expires_at <= absolute_expires_at
    ),
    CONSTRAINT fk_customer_access_sessions_customer_shop
        FOREIGN KEY (customer_id, barbershop_id)
        REFERENCES customers (id, barbershop_id)
);

CREATE INDEX ix_customer_access_sessions_customer_shop
    ON customer_access_sessions (customer_id, barbershop_id);

CREATE INDEX ix_customer_access_sessions_expiry
    ON customer_access_sessions (expires_at, absolute_expires_at)
    WHERE revoked_at IS NULL;

CREATE TABLE customer_access_session_appointments (
    id UUID NOT NULL,
    session_id UUID NOT NULL,
    appointment_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    barber_id UUID NOT NULL,
    barbershop_id UUID NOT NULL,
    granted_at TIMESTAMP NOT NULL,
    CONSTRAINT customer_access_session_appointments_pkey PRIMARY KEY (id),
    CONSTRAINT uq_customer_access_session_appointment UNIQUE (session_id, appointment_id),
    CONSTRAINT fk_customer_access_session_appointments_session_scope
        FOREIGN KEY (session_id, customer_id, barbershop_id)
        REFERENCES customer_access_sessions (id, customer_id, barbershop_id),
    CONSTRAINT fk_customer_access_session_appointments_appointment_scope
        FOREIGN KEY (appointment_id, customer_id, barber_id)
        REFERENCES appointments (id, customer_id, barber_id),
    CONSTRAINT fk_customer_access_session_appointments_customer_shop
        FOREIGN KEY (customer_id, barbershop_id)
        REFERENCES customers (id, barbershop_id),
    CONSTRAINT fk_customer_access_session_appointments_barber_shop
        FOREIGN KEY (barber_id, barbershop_id)
        REFERENCES barbers (id, barbershop_id)
);

CREATE INDEX ix_customer_access_session_appointments_appointment
    ON customer_access_session_appointments (appointment_id);

CREATE TABLE customer_access_recovery_tokens (
    id UUID NOT NULL,
    barbershop_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    issued_by_admin_id UUID NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    redeemed_at TIMESTAMP,
    CONSTRAINT customer_access_recovery_tokens_pkey PRIMARY KEY (id),
    CONSTRAINT uq_customer_access_recovery_token_hash UNIQUE (token_hash),
    CONSTRAINT uq_customer_access_recovery_token_scope UNIQUE (id, customer_id, barbershop_id),
    CONSTRAINT ck_customer_access_recovery_token_expiry CHECK (created_at < expires_at),
    CONSTRAINT fk_customer_access_recovery_tokens_customer_shop
        FOREIGN KEY (customer_id, barbershop_id)
        REFERENCES customers (id, barbershop_id),
    CONSTRAINT fk_customer_access_recovery_tokens_admin_shop
        FOREIGN KEY (issued_by_admin_id, barbershop_id)
        REFERENCES admin_users (id, barbershop_id)
);

CREATE INDEX ix_customer_access_recovery_tokens_customer
    ON customer_access_recovery_tokens (customer_id, barbershop_id);

CREATE INDEX ix_customer_access_recovery_tokens_expiry
    ON customer_access_recovery_tokens (expires_at)
    WHERE redeemed_at IS NULL;

CREATE TABLE customer_access_recovery_token_appointments (
    id UUID NOT NULL,
    recovery_token_id UUID NOT NULL,
    appointment_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    barber_id UUID NOT NULL,
    barbershop_id UUID NOT NULL,
    granted_at TIMESTAMP NOT NULL,
    CONSTRAINT customer_access_recovery_token_appointments_pkey PRIMARY KEY (id),
    CONSTRAINT uq_customer_access_recovery_token_appointment UNIQUE (recovery_token_id, appointment_id),
    CONSTRAINT fk_customer_access_recovery_token_appointments_token_scope
        FOREIGN KEY (recovery_token_id, customer_id, barbershop_id)
        REFERENCES customer_access_recovery_tokens (id, customer_id, barbershop_id),
    CONSTRAINT fk_customer_access_recovery_appts_appointment_scope
        FOREIGN KEY (appointment_id, customer_id, barber_id)
        REFERENCES appointments (id, customer_id, barber_id),
    CONSTRAINT fk_customer_access_recovery_token_appointments_customer_shop
        FOREIGN KEY (customer_id, barbershop_id)
        REFERENCES customers (id, barbershop_id),
    CONSTRAINT fk_customer_access_recovery_token_appointments_barber_shop
        FOREIGN KEY (barber_id, barbershop_id)
        REFERENCES barbers (id, barbershop_id)
);

CREATE INDEX ix_customer_access_recovery_token_appointments_token
    ON customer_access_recovery_token_appointments (recovery_token_id);

ALTER TABLE push_subscriptions
    ADD COLUMN access_session_id UUID;

ALTER TABLE push_subscriptions
    ADD CONSTRAINT fk_push_subscriptions_customer_access_session
        FOREIGN KEY (access_session_id, customer_id)
        REFERENCES customer_access_sessions (id, customer_id);

CREATE INDEX ix_push_subscriptions_access_session_id
    ON push_subscriptions (access_session_id);
