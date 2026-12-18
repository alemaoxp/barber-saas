package com.barbersaas.customeraccess.dto;

import com.barbersaas.appointments.enums.AppointmentStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record CustomerAppointmentForRecoveryResponse(
        UUID id,
        LocalDateTime appointmentDateTime,
        AppointmentStatus status,
        List<String> services) {
}
