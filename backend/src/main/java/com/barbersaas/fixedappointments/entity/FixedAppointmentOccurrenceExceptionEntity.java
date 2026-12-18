package com.barbersaas.fixedappointments.entity;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.fixedappointments.model.FixedAppointmentExceptionType;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "fixed_appointment_occurrence_exceptions",
        uniqueConstraints = @UniqueConstraint(name = "uq_fixed_appointment_occurrence_exception",
                columnNames = {"series_id", "original_occurrence_date"}))
public class FixedAppointmentOccurrenceExceptionEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "series_id", nullable = false)
    private FixedAppointmentSeriesEntity series;

    @Column(name = "original_occurrence_date", nullable = false)
    private LocalDate originalOccurrenceDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "exception_type", nullable = false, length = 16)
    private FixedAppointmentExceptionType exceptionType;

    @Column(name = "replacement_date_time")
    private LocalDateTime replacementDateTime;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "appointment_id")
    private AppointmentEntity appointment;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public FixedAppointmentSeriesEntity getSeries() { return series; }
    public void setSeries(FixedAppointmentSeriesEntity series) { this.series = series; }
    public LocalDate getOriginalOccurrenceDate() { return originalOccurrenceDate; }
    public void setOriginalOccurrenceDate(LocalDate originalOccurrenceDate) { this.originalOccurrenceDate = originalOccurrenceDate; }
    public FixedAppointmentExceptionType getExceptionType() { return exceptionType; }
    public void setExceptionType(FixedAppointmentExceptionType exceptionType) { this.exceptionType = exceptionType; }
    public LocalDateTime getReplacementDateTime() { return replacementDateTime; }
    public void setReplacementDateTime(LocalDateTime replacementDateTime) { this.replacementDateTime = replacementDateTime; }
    public AppointmentEntity getAppointment() { return appointment; }
    public void setAppointment(AppointmentEntity appointment) { this.appointment = appointment; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
