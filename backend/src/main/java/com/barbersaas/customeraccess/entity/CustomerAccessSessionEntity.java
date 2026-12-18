package com.barbersaas.customeraccess.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "customer_access_sessions", indexes = {
        @Index(name = "ix_customer_access_sessions_customer_shop", columnList = "customer_id,barbershop_id"),
        @Index(name = "ix_customer_access_sessions_expiry", columnList = "expires_at,absolute_expires_at")
})
public class CustomerAccessSessionEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "barbershop_id", nullable = false)
    private UUID barbershopId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "token_hash", nullable = false, length = 64, unique = true)
    private String tokenHash;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "last_used_at", nullable = false)
    private LocalDateTime lastUsedAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "absolute_expires_at", nullable = false)
    private LocalDateTime absoluteExpiresAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    protected CustomerAccessSessionEntity() {
    }

    public CustomerAccessSessionEntity(UUID barbershopId, UUID customerId, String tokenHash,
                                       LocalDateTime createdAt, LocalDateTime lastUsedAt,
                                       LocalDateTime expiresAt, LocalDateTime absoluteExpiresAt) {
        this.barbershopId = barbershopId;
        this.customerId = customerId;
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
        this.lastUsedAt = lastUsedAt;
        this.expiresAt = expiresAt;
        this.absoluteExpiresAt = absoluteExpiresAt;
    }

    public UUID getId() { return id; }
    public UUID getBarbershopId() { return barbershopId; }
    public UUID getCustomerId() { return customerId; }
    public String getTokenHash() { return tokenHash; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getLastUsedAt() { return lastUsedAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public LocalDateTime getAbsoluteExpiresAt() { return absoluteExpiresAt; }
    public LocalDateTime getRevokedAt() { return revokedAt; }

    public void setLastUsedAt(LocalDateTime lastUsedAt) { this.lastUsedAt = lastUsedAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public void setRevokedAt(LocalDateTime revokedAt) { this.revokedAt = revokedAt; }
}
