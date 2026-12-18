package com.barbersaas.appointments.dto;

import com.barbersaas.appointments.enums.AppointmentStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public class PublicAppointmentResponse extends AppointmentResponse {
    private boolean remindersEnabled;

    public PublicAppointmentResponse() {}

    public PublicAppointmentResponse(UUID id, UUID customerId, List<UUID> serviceIds, BigDecimal totalPrice,
                                     LocalDateTime appointmentDateTime, AppointmentStatus status,
                                     String notes, LocalDateTime createdAt) {
        super(id, customerId, serviceIds, totalPrice, appointmentDateTime, status, notes, createdAt);
    }

    public boolean isRemindersEnabled() { return remindersEnabled; }
    public void setRemindersEnabled(boolean remindersEnabled) { this.remindersEnabled = remindersEnabled; }
}
