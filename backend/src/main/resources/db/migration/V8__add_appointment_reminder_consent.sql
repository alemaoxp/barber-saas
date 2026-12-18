ALTER TABLE customer_access_session_appointments
    ADD COLUMN reminders_enabled BOOLEAN NOT NULL DEFAULT FALSE;
