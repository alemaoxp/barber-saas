package com.barbersaas.fixedappointments.dto;

import com.barbersaas.fixedappointments.model.FixedAppointmentExceptionType;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record FixedAppointmentOccurrenceResolution(
        @NotNull LocalDate originalDate,
        @NotNull FixedAppointmentExceptionType type,
        LocalDateTime replacementDateTime) { }
