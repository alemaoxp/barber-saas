package com.barbersaas.fixedappointments.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class FixedAppointmentSeriesServiceId implements Serializable {
    @Column(name = "series_id")
    private UUID seriesId;
    @Column(name = "service_id")
    private UUID serviceId;

    public FixedAppointmentSeriesServiceId() { }
    public FixedAppointmentSeriesServiceId(UUID seriesId, UUID serviceId) {
        this.seriesId = seriesId;
        this.serviceId = serviceId;
    }
    public UUID getSeriesId() { return seriesId; }
    public UUID getServiceId() { return serviceId; }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof FixedAppointmentSeriesServiceId that)) return false;
        return Objects.equals(seriesId, that.seriesId) && Objects.equals(serviceId, that.serviceId);
    }
    @Override public int hashCode() { return Objects.hash(seriesId, serviceId); }
}
