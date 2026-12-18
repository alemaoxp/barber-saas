package com.barbersaas.fixedappointments.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

public record FixedAppointmentOverrideRequest(@NotNull LocalDateTime replacementDateTime) { }
