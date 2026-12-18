CREATE TABLE appointment_reminder_deliveries (
    id UUID NOT NULL PRIMARY KEY,
    appointment_id UUID NOT NULL REFERENCES appointments(id),
    appointment_date_time TIMESTAMP NOT NULL,
    kind VARCHAR(8) NOT NULL,
    endpoint_fingerprint CHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL,
    claimed_at TIMESTAMP NOT NULL,
    completed_at TIMESTAMP,
    diagnostic VARCHAR(160),
    CONSTRAINT ck_appointment_reminder_kind
        CHECK (kind IN ('H24', 'H2')),
    CONSTRAINT ck_appointment_reminder_status
        CHECK (status IN ('CLAIMED', 'ACCEPTED', 'REJECTED', 'UNKNOWN')),
    CONSTRAINT ck_appointment_reminder_endpoint_fingerprint
        CHECK (endpoint_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ux_appointment_reminder_delivery_key
        UNIQUE (appointment_id, appointment_date_time, kind, endpoint_fingerprint)
);

CREATE INDEX ix_appointments_reminder_due
    ON appointments (status, appointment_date_time);
