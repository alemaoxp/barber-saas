package com.barbersaas.fixedappointments.repository;

import com.barbersaas.fixedappointments.entity.FixedAppointmentSeriesEntity;
import com.barbersaas.fixedappointments.model.FixedAppointmentExceptionType;
import com.barbersaas.fixedappointments.model.FixedAppointmentSeriesStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FixedAppointmentSeriesRepository extends JpaRepository<FixedAppointmentSeriesEntity, UUID> {
    List<FixedAppointmentSeriesEntity> findByBarbershopIdOrderByCreatedAtDesc(UUID barbershopId);
    List<FixedAppointmentSeriesEntity> findByBarberIdAndStatus(UUID barberId, FixedAppointmentSeriesStatus status);

    @Query("""
            select distinct s from FixedAppointmentSeriesEntity s
            where s.barber.id = :barberId and s.status = :status
              and (
                (not exists (select w from FixedAppointmentActiveWindowEntity w where w.series.id = s.id)
                  and s.startDate <= :rangeThrough
                  and (s.endDate is null or s.endDate >= :rangeFrom))
                or exists (select w from FixedAppointmentActiveWindowEntity w
                  where w.series.id = s.id and w.startsOn <= :rangeThrough
                    and (w.endsOn is null or w.endsOn >= :rangeFrom))
                or exists (select e from FixedAppointmentOccurrenceExceptionEntity e
                  where e.series.id = s.id and e.exceptionType = :overrideType
                    and e.replacementDateTime >= :replacementFrom
                    and e.replacementDateTime < :replacementThrough
                    and (
                      (not exists (select w from FixedAppointmentActiveWindowEntity w where w.series.id = s.id)
                        and e.originalOccurrenceDate >= s.startDate
                        and (s.endDate is null or e.originalOccurrenceDate <= s.endDate))
                      or exists (select w from FixedAppointmentActiveWindowEntity w
                        where w.series.id = s.id
                          and e.originalOccurrenceDate >= w.startsOn
                          and (w.endsOn is null or e.originalOccurrenceDate <= w.endsOn))
                    ))
              )
            """)
    List<FixedAppointmentSeriesEntity> findPotentialConflictCandidates(
            @Param("barberId") UUID barberId,
            @Param("status") FixedAppointmentSeriesStatus status,
            @Param("rangeFrom") LocalDate rangeFrom,
            @Param("rangeThrough") LocalDate rangeThrough,
            @Param("replacementFrom") LocalDateTime replacementFrom,
            @Param("replacementThrough") LocalDateTime replacementThrough,
            @Param("overrideType") FixedAppointmentExceptionType overrideType);

    Optional<FixedAppointmentSeriesEntity> findByIdAndBarbershopId(UUID id, UUID barbershopId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from FixedAppointmentSeriesEntity s where s.id = :id and s.barbershop.id = :barbershopId")
    Optional<FixedAppointmentSeriesEntity> findByIdAndBarbershopIdForUpdate(
            @Param("id") UUID id, @Param("barbershopId") UUID barbershopId);
}
