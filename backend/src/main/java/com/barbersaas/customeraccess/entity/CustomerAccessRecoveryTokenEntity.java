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
@Table(name = "customer_access_recovery_tokens", uniqueConstraints = {
        @UniqueConstraint(name = "uq_customer_access_recovery_token_hash", columnNames = "token_hash"),
        @UniqueConstraint(name = "uq_customer_access_recovery_token_scope", columnNames = {"id", "customer_id", "barbershop_id"})
})
public class CustomerAccessRecoveryTokenEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "barbershop_id", nullable = false)
    private UUID barbershopId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "issued_by_admin_id", nullable = false)
    private UUID issuedByAdminId;

    @Column(name = "token_hash", nullable = false, length = 64, unique = true)
    private String tokenHash;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "redeemed_at")
    private LocalDateTime redeemedAt;

    protected CustomerAccessRecoveryTokenEntity() {
    }

    public CustomerAccessRecoveryTokenEntity(UUID barbershopId, UUID customerId, UUID issuedByAdminId,
                                             String tokenHash, LocalDateTime createdAt, LocalDateTime expiresAt) {
        this.barbershopId = barbershopId;
        this.customerId = customerId;
        this.issuedByAdminId = issuedByAdminId;
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public UUID getId() { return id; }
    public UUID getBarbershopId() { return barbershopId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getIssuedByAdminId() { return issuedByAdminId; }
    public String getTokenHash() { return tokenHash; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public LocalDateTime getRedeemedAt() { return redeemedAt; }

    public void setRedeemedAt(LocalDateTime redeemedAt) { this.redeemedAt = redeemedAt; }
}
