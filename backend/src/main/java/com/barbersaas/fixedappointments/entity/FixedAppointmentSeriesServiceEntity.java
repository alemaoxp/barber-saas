package com.barbersaas.fixedappointments.entity;

import com.barbersaas.services.entity.ServiceEntity;
import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "fixed_appointment_series_services")
public class FixedAppointmentSeriesServiceEntity {
    @EmbeddedId
    private FixedAppointmentSeriesServiceId id;

    @MapsId("seriesId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "series_id", nullable = false)
    private FixedAppointmentSeriesEntity series;

    @MapsId("serviceId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "service_id", nullable = false)
    private ServiceEntity service;

    @Column(name = "barbershop_id", nullable = false)
    private java.util.UUID barbershopId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public FixedAppointmentSeriesServiceEntity() { }
    public FixedAppointmentSeriesServiceEntity(FixedAppointmentSeriesEntity series, ServiceEntity service) {
        this.id = new FixedAppointmentSeriesServiceId(series.getId(), service.getId());
        this.series = series;
        this.service = service;
        this.barbershopId = series.getBarbershop().getId();
    }
    public FixedAppointmentSeriesServiceId getId() { return id; }
    public FixedAppointmentSeriesEntity getSeries() { return series; }
    public ServiceEntity getService() { return service; }
    public java.util.UUID getBarbershopId() { return barbershopId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
