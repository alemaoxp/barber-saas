ALTER TABLE fixed_appointment_series
    ADD COLUMN weekday_ordinal VARCHAR(16);

ALTER TABLE fixed_appointment_series
    DROP CONSTRAINT ck_fixed_appointment_series_recurrence;

ALTER TABLE fixed_appointment_series
    ADD CONSTRAINT ck_fixed_appointment_series_recurrence CHECK (
        (recurrence = 'WEEKLY' AND day_of_week IN (
            'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'
        ) AND day_of_month IS NULL AND weekday_ordinal IS NULL)
        OR (recurrence = 'MONTHLY' AND day_of_week IS NULL
            AND day_of_month BETWEEN 1 AND 31 AND weekday_ordinal IS NULL)
        OR (recurrence = 'MONTHLY_WEEKDAY' AND day_of_week IN (
            'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'
        ) AND day_of_month IS NULL AND weekday_ordinal IN (
            'FIRST', 'SECOND', 'THIRD', 'FOURTH', 'LAST'
        ))
    );
