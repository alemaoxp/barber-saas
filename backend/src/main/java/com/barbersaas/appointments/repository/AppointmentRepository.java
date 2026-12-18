package com.barbersaas.appointments.repository;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Collection;
import java.util.UUID;

public interface AppointmentRepository extends JpaRepository<AppointmentEntity, UUID> {

    Optional<AppointmentEntity> findByIdAndBarberId(
            UUID appointmentId,
            UUID barberId
    );

    boolean existsByIdAndBarberId(UUID appointmentId, UUID barberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM AppointmentEntity a
            WHERE a.id = :appointmentId
              AND a.barber.id = :barberId
            """)
    Optional<AppointmentEntity> findByIdAndBarberIdForUpdate(
            @Param("appointmentId") UUID appointmentId,
            @Param("barberId") UUID barberId);

    @Query("""
            SELECT a.id AS appointmentId, a.barber.id AS barberId
            FROM AppointmentEntity a
            WHERE a.cancelToken = :token
            """)
    Optional<AppointmentCancellationReference> findCancellationReferenceByCancelToken(
            @Param("token") String token);

    interface AppointmentCancellationReference {
        UUID getAppointmentId();
        UUID getBarberId();
    }

    Optional<AppointmentEntity> findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
            UUID fixedAppointmentSeriesId, LocalDate fixedOriginalOccurrenceDate);

    List<AppointmentEntity> findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
            UUID fixedAppointmentSeriesId, LocalDateTime fromDateTime);

    List<AppointmentEntity> findByFixedAppointmentSeriesIdAndAppointmentDateTimeBetweenOrderByAppointmentDateTimeAsc(
            UUID fixedAppointmentSeriesId, LocalDateTime fromDateTime, LocalDateTime throughDateTime);

    List<AppointmentEntity> findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDateGreaterThanEqualOrderByFixedOriginalOccurrenceDateAsc(
            UUID fixedAppointmentSeriesId, LocalDate fixedOriginalOccurrenceDate);

    List<AppointmentEntity> findByBarberId(
            UUID barberId
    );

    List<AppointmentEntity> findByCustomerIdOrderByAppointmentDateTimeDesc(
            UUID customerId
    );

    List<AppointmentEntity> findAllByIdInAndBarberIdOrderByAppointmentDateTimeAsc(
            Collection<UUID> appointmentIds, UUID barberId);

    List<AppointmentEntity> findByCustomerIdAndBarberIdOrderByAppointmentDateTimeAsc(
            UUID customerId, UUID barberId);

    List<AppointmentEntity> findByBarberIdAndAppointmentDateTimeBetween(
            UUID barberId,
            LocalDateTime start,
            LocalDateTime end
    );

    @Query(value = """
            SELECT * FROM appointments
            WHERE barber_id = :barberId
              AND status = 'SCHEDULED'
              AND appointment_date_time >= :startInclusive
              AND appointment_date_time < :endExclusive
            ORDER BY appointment_date_time
            """, nativeQuery = true)
    List<AppointmentEntity> findScheduledForFixedSeriesValidation(
            @Param("barberId") UUID barberId,
            @Param("startInclusive") LocalDateTime startInclusive,
            @Param("endExclusive") LocalDateTime endExclusive);

    @Query("""
            SELECT a.fixedAppointmentSeriesId AS seriesId,
                   a.fixedOriginalOccurrenceDate AS originalOccurrenceDate
            FROM AppointmentEntity a
            WHERE a.barber.id = :barberId
              AND a.fixedAppointmentSeriesId IS NOT NULL
              AND a.appointmentDateTime >= :startInclusive
              AND a.appointmentDateTime < :endExclusive
            """)
    List<MaterializedOccurrenceDate> findMaterializedOccurrenceDatesForFixedSeriesValidation(
            @Param("barberId") UUID barberId,
            @Param("startInclusive") LocalDateTime startInclusive,
            @Param("endExclusive") LocalDateTime endExclusive);

    interface MaterializedOccurrenceDate {
        UUID getSeriesId();
        LocalDate getOriginalOccurrenceDate();
    }

    @EntityGraph(attributePaths = "customer")
    List<AppointmentEntity> findByStatusAndAppointmentDateTimeBetween(
            AppointmentStatus status,
            LocalDateTime start,
            LocalDateTime end);

    boolean existsByIdAndStatusAndAppointmentDateTime(
            UUID appointmentId,
            AppointmentStatus status,
            LocalDateTime appointmentDateTime);

    Optional<AppointmentEntity>
    findFirstByBarberIdAndStatusAndAppointmentDateTimeAfterOrderByAppointmentDateTimeAsc(
            UUID barberId,
            AppointmentStatus status,
            LocalDateTime appointmentDateTime
    );

    Optional<AppointmentEntity> findByCancelToken(
            String cancelToken
    );

    boolean existsByBarberIdAndAppointmentDateTime(
            UUID barberId,
            LocalDateTime appointmentDateTime
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT a
            FROM AppointmentEntity a
            WHERE a.barber.id = :barberId
            AND a.appointmentDateTime = :appointmentDateTime
            """)
    Optional<AppointmentEntity> findByBarberIdAndAppointmentDateTimeForUpdate(
            @Param("barberId") UUID barberId,
            @Param("appointmentDateTime") LocalDateTime appointmentDateTime
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT a
        FROM AppointmentEntity a
        WHERE a.id = :appointmentId
        """)
    Optional<AppointmentEntity> findByIdForUpdate(
            @Param("appointmentId") UUID appointmentId
    );
}
