package com.barbersaas.customeraccess.repository;

import com.barbersaas.customeraccess.entity.CustomerAccessSessionAppointmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

public interface CustomerAccessSessionAppointmentRepository
        extends JpaRepository<CustomerAccessSessionAppointmentEntity, UUID> {
    boolean existsBySessionIdAndAppointmentId(UUID sessionId, UUID appointmentId);

    java.util.Optional<CustomerAccessSessionAppointmentEntity> findBySessionIdAndAppointmentId(
            UUID sessionId, UUID appointmentId);

    List<CustomerAccessSessionAppointmentEntity> findAllBySessionId(UUID sessionId);

    List<CustomerAccessSessionAppointmentEntity> findAllByAppointmentId(UUID appointmentId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            UPDATE CustomerAccessSessionAppointmentEntity appointmentGrant
            SET appointmentGrant.remindersEnabled = :enabled
            WHERE appointmentGrant.sessionId = :sessionId
              AND appointmentGrant.appointmentId = :appointmentId
            """)
    int updateRemindersEnabled(@Param("sessionId") UUID sessionId,
                               @Param("appointmentId") UUID appointmentId,
                               @Param("enabled") boolean enabled);
}
