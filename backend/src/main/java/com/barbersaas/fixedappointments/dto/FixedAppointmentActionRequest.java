package com.barbersaas.fixedappointments.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

public record FixedAppointmentActionRequest(@NotNull LocalDate effectiveFrom) { }
