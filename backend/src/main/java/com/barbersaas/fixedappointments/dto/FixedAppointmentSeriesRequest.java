package com.barbersaas.fixedappointments.dto;

import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.fixedappointments.model.FixedAppointmentWeekdayOrdinal;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record FixedAppointmentSeriesRequest(
        @NotNull UUID barberId,
        @NotBlank String customerName,
        @NotBlank String customerPhone,
        @NotEmpty List<@NotNull UUID> serviceIds,
        @NotNull FixedAppointmentRecurrence recurrence,
        DayOfWeek dayOfWeek,
        Integer dayOfMonth,
        FixedAppointmentWeekdayOrdinal weekdayOrdinal,
        @NotNull LocalTime appointmentTime,
        @NotNull LocalDate startDate,
        LocalDate endDate,
        List<@jakarta.validation.Valid FixedAppointmentOccurrenceResolution> resolutions) {

    public FixedAppointmentSeriesRequest(UUID barberId, String customerName, String customerPhone,
            List<UUID> serviceIds, FixedAppointmentRecurrence recurrence, DayOfWeek dayOfWeek,
            Integer dayOfMonth, LocalTime appointmentTime, LocalDate startDate, LocalDate endDate,
            List<FixedAppointmentOccurrenceResolution> resolutions) {
        this(barberId, customerName, customerPhone, serviceIds, recurrence, dayOfWeek, dayOfMonth,
                null, appointmentTime, startDate, endDate, resolutions);
    }
}
