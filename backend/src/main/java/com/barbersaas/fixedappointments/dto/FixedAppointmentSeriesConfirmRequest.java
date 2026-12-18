package com.barbersaas.fixedappointments.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

public record FixedAppointmentSeriesConfirmRequest(
        @NotNull @Valid FixedAppointmentSeriesEditRequest edit,
        @NotBlank String previewToken,
        List<UUID> detachAppointmentIds) { }
