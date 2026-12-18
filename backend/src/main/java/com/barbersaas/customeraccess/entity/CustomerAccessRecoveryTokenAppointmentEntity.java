package com.barbersaas.customeraccess.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "customer_access_recovery_token_appointments", uniqueConstraints =
        @UniqueConstraint(name = "uq_customer_access_recovery_token_appointment", columnNames = {"recovery_token_id", "appointment_id"}))
public class CustomerAccessRecoveryTokenAppointmentEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "recovery_token_id", nullable = false)
    private UUID recoveryTokenId;

    @Column(name = "appointment_id", nullable = false)
    private UUID appointmentId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "barber_id", nullable = false)
    private UUID barberId;

    @Column(name = "barbershop_id", nullable = false)
    private UUID barbershopId;

    @Column(name = "granted_at", nullable = false)
    private LocalDateTime grantedAt;

    protected CustomerAccessRecoveryTokenAppointmentEntity() {
    }

    public CustomerAccessRecoveryTokenAppointmentEntity(UUID recoveryTokenId, UUID appointmentId, UUID customerId,
                                                        UUID barberId, UUID barbershopId, LocalDateTime grantedAt) {
        this.recoveryTokenId = recoveryTokenId;
        this.appointmentId = appointmentId;
        this.customerId = customerId;
        this.barberId = barberId;
        this.barbershopId = barbershopId;
        this.grantedAt = grantedAt;
    }

    public UUID getId() { return id; }
    public UUID getRecoveryTokenId() { return recoveryTokenId; }
    public UUID getAppointmentId() { return appointmentId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getBarberId() { return barberId; }
    public UUID getBarbershopId() { return barbershopId; }
    public LocalDateTime getGrantedAt() { return grantedAt; }
}
