package com.barbersaas.appointments.service;

import com.barbersaas.appointments.dto.PublicAppointmentResponse;

public record PublicAppointmentCreationResult(PublicAppointmentResponse appointment, String newSessionToken) {
}
