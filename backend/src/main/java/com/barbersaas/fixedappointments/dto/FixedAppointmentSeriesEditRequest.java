package com.barbersaas.fixedappointments.dto;

import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.fixedappointments.model.FixedAppointmentWeekdayOrdinal;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record FixedAppointmentSeriesEditRequest(
        @NotNull LocalDate effectiveFrom,
        @NotNull FixedAppointmentRecurrence recurrence,
        DayOfWeek dayOfWeek,
        Integer dayOfMonth,
        FixedAppointmentWeekdayOrdinal weekdayOrdinal,
        @NotNull LocalTime appointmentTime,
        LocalDate endDate,
        @NotEmpty List<@NotNull UUID> serviceIds) {

    public FixedAppointmentSeriesEditRequest(LocalDate effectiveFrom, FixedAppointmentRecurrence recurrence,
            DayOfWeek dayOfWeek, Integer dayOfMonth, LocalTime appointmentTime,
            LocalDate endDate, List<UUID> serviceIds) {
        this(effectiveFrom, recurrence, dayOfWeek, dayOfMonth, null, appointmentTime, endDate, serviceIds);
    }
}
