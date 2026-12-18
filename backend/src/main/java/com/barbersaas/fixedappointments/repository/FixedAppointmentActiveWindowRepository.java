package com.barbersaas.fixedappointments.repository;

import com.barbersaas.fixedappointments.entity.FixedAppointmentActiveWindowEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Collection;
import java.util.UUID;

public interface FixedAppointmentActiveWindowRepository extends JpaRepository<FixedAppointmentActiveWindowEntity, UUID> {
    List<FixedAppointmentActiveWindowEntity> findBySeriesIdOrderByStartsOn(UUID seriesId);

    @Query("select w from FixedAppointmentActiveWindowEntity w "
            + "where w.series.id in :seriesIds order by w.series.id, w.startsOn")
    List<FixedAppointmentActiveWindowEntity> findBySeriesIdInOrderBySeriesIdAscStartsOnAsc(
            @Param("seriesIds") Collection<UUID> seriesIds);

    void deleteBySeriesIdAndStartsOnGreaterThanEqual(UUID seriesId, java.time.LocalDate startsOn);
}
