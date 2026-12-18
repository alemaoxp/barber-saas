package com.barbersaas.fixedappointments.repository;

import com.barbersaas.fixedappointments.entity.FixedAppointmentSeriesServiceEntity;
import com.barbersaas.fixedappointments.entity.FixedAppointmentSeriesServiceId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FixedAppointmentSeriesServiceRepository extends JpaRepository<FixedAppointmentSeriesServiceEntity, FixedAppointmentSeriesServiceId> {
    List<FixedAppointmentSeriesServiceEntity> findByIdSeriesId(UUID seriesId);
    void deleteBySeriesId(UUID seriesId);
}
