package com.barbersaas.fixedappointments.repository;

import com.barbersaas.fixedappointments.entity.FixedAppointmentOccurrenceExceptionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FixedAppointmentOccurrenceExceptionRepository extends JpaRepository<FixedAppointmentOccurrenceExceptionEntity, UUID> {
    List<FixedAppointmentOccurrenceExceptionEntity> findBySeriesId(UUID seriesId);

    @Query("select e from FixedAppointmentOccurrenceExceptionEntity e "
            + "where e.series.id in :seriesIds order by e.series.id, e.originalOccurrenceDate")
    List<FixedAppointmentOccurrenceExceptionEntity> findBySeriesIdInOrderBySeriesIdAscOriginalOccurrenceDateAsc(
            @Param("seriesIds") Collection<UUID> seriesIds);

    Optional<FixedAppointmentOccurrenceExceptionEntity> findBySeriesIdAndOriginalOccurrenceDate(UUID seriesId, LocalDate originalOccurrenceDate);
    boolean existsBySeriesIdAndOriginalOccurrenceDate(UUID seriesId, LocalDate originalOccurrenceDate);
}
