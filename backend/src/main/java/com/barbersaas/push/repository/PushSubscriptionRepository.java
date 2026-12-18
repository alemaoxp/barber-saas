package com.barbersaas.push.repository;

import com.barbersaas.push.entity.PushSubscriptionEntity;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.LocalDateTime;

@Repository
public interface PushSubscriptionRepository extends JpaRepository<PushSubscriptionEntity, UUID> {

    Optional<PushSubscriptionEntity> findByEndpoint(String endpoint);

    List<PushSubscriptionEntity> findAllByCustomerId(UUID customerId);

    @Query("""
            SELECT DISTINCT subscription
            FROM PushSubscriptionEntity subscription
            JOIN CustomerAccessSessionEntity session ON session.id = subscription.accessSessionId
            JOIN CustomerAccessSessionAppointmentEntity grant ON grant.sessionId = session.id
            WHERE grant.appointmentId = :appointmentId
              AND grant.customerId = subscription.customer.id
              AND session.revokedAt IS NULL
              AND session.expiresAt > :now
              AND session.absoluteExpiresAt > :now
            """)
    List<PushSubscriptionEntity> findAllForAppointment(
            @Param("appointmentId") UUID appointmentId,
            @Param("now") LocalDateTime now);

    @Query("""
            SELECT DISTINCT subscription
            FROM PushSubscriptionEntity subscription
            JOIN CustomerAccessSessionEntity session ON session.id = subscription.accessSessionId
            JOIN CustomerAccessSessionAppointmentEntity appointmentGrant ON appointmentGrant.sessionId = session.id
            WHERE appointmentGrant.appointmentId = :appointmentId
              AND appointmentGrant.customerId = subscription.customer.id
              AND appointmentGrant.remindersEnabled = true
              AND session.revokedAt IS NULL
              AND session.expiresAt > :now
              AND session.absoluteExpiresAt > :now
            """)
    List<PushSubscriptionEntity> findAllForReminderAppointment(
            @Param("appointmentId") UUID appointmentId,
            @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query(value = """
            INSERT INTO push_subscriptions
                (id, customer_id, access_session_id, endpoint, p256dh, auth, created_at, updated_at)
            VALUES
                (:id, :customerId, :sessionId, :endpoint, :p256dh, :auth, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            ON CONFLICT (endpoint) DO UPDATE
            SET p256dh = EXCLUDED.p256dh,
                auth = EXCLUDED.auth,
                access_session_id = EXCLUDED.access_session_id,
                updated_at = CURRENT_TIMESTAMP
            WHERE push_subscriptions.customer_id = EXCLUDED.customer_id
              AND (push_subscriptions.access_session_id IS NULL
                   OR push_subscriptions.access_session_id = EXCLUDED.access_session_id
                   OR EXISTS (
                       SELECT 1
                       FROM customer_access_sessions previous_session
                       WHERE previous_session.id = push_subscriptions.access_session_id
                         AND previous_session.customer_id = push_subscriptions.customer_id
                         AND (previous_session.revoked_at IS NOT NULL
                              OR previous_session.expires_at <= :now
                              OR previous_session.absolute_expires_at <= :now)
                   ))
            """, nativeQuery = true)
    int upsertForSession(
            @Param("id") UUID id,
            @Param("customerId") UUID customerId,
            @Param("sessionId") UUID sessionId,
            @Param("endpoint") String endpoint,
            @Param("p256dh") String p256dh,
            @Param("auth") String auth,
            @Param("now") LocalDateTime now);
}
