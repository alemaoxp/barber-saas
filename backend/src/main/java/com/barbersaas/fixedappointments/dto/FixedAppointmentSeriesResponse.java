package com.barbersaas.fixedappointments.dto;

import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.fixedappointments.model.FixedAppointmentSeriesStatus;
import com.barbersaas.fixedappointments.model.FixedAppointmentWeekdayOrdinal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record FixedAppointmentSeriesResponse(
        UUID id,
        UUID customerId,
        String customerName,
        String customerPhone,
        UUID barberId,
        String barberName,
        FixedAppointmentRecurrence recurrence,
        DayOfWeek dayOfWeek,
        Integer dayOfMonth,
        FixedAppointmentWeekdayOrdinal weekdayOrdinal,
        LocalTime appointmentTime,
        LocalDate startDate,
        LocalDate endDate,
        FixedAppointmentSeriesStatus status,
        long revision,
        List<UUID> serviceIds,
        LocalDateTime nextOccurrence,
        long scheduledAppointmentsPreserved) { }
