package com.barbersaas.fixedappointments.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;

public record FixedAppointmentPattern(
        FixedAppointmentRecurrence recurrence,
        DayOfWeek dayOfWeek,
        Integer dayOfMonth,
        FixedAppointmentWeekdayOrdinal weekdayOrdinal,
        LocalTime localTime,
        LocalDate startDate,
        LocalDate endDate) {

    public FixedAppointmentPattern(FixedAppointmentRecurrence recurrence, DayOfWeek dayOfWeek,
                                   Integer dayOfMonth, LocalTime localTime,
                                   LocalDate startDate, LocalDate endDate) {
        this(recurrence, dayOfWeek, dayOfMonth, null, localTime, startDate, endDate);
    }

    public FixedAppointmentPattern {
        Objects.requireNonNull(recurrence, "recurrence");
        Objects.requireNonNull(localTime, "localTime");
        Objects.requireNonNull(startDate, "startDate");
        if (endDate != null && endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("A data final não pode anteceder a data inicial.");
        }
        if (recurrence == FixedAppointmentRecurrence.WEEKLY) {
            if (dayOfWeek == null || dayOfMonth != null || weekdayOrdinal != null) {
                throw new IllegalArgumentException("Recorrência semanal não aceita dia do mês.");
            }
        } else if (recurrence == FixedAppointmentRecurrence.MONTHLY) {
            if (dayOfMonth == null || dayOfMonth < 1 || dayOfMonth > 31
                    || dayOfWeek != null || weekdayOrdinal != null) {
                throw new IllegalArgumentException("Recorrência mensal exige somente um dia válido do mês.");
            }
        } else if (dayOfWeek == null || dayOfMonth != null || weekdayOrdinal == null) {
            throw new IllegalArgumentException(
                    "Recorrência mensal por dia da semana exige posição e dia da semana.");
        }
    }

    public static FixedAppointmentPattern weekly(DayOfWeek dayOfWeek, LocalTime localTime,
                                                  LocalDate startDate, LocalDate endDate) {
        return new FixedAppointmentPattern(FixedAppointmentRecurrence.WEEKLY, dayOfWeek,
                null, null, localTime, startDate, endDate);
    }

    public static FixedAppointmentPattern monthly(int dayOfMonth, LocalTime localTime,
                                                   LocalDate startDate, LocalDate endDate) {
        return new FixedAppointmentPattern(FixedAppointmentRecurrence.MONTHLY, null,
                dayOfMonth, null, localTime, startDate, endDate);
    }

    public static FixedAppointmentPattern monthlyWeekday(FixedAppointmentWeekdayOrdinal ordinal,
                                                          DayOfWeek dayOfWeek,
                                                          LocalTime localTime,
                                                          LocalDate startDate,
                                                          LocalDate endDate) {
        return new FixedAppointmentPattern(FixedAppointmentRecurrence.MONTHLY_WEEKDAY, dayOfWeek,
                null, ordinal, localTime, startDate, endDate);
    }
}
