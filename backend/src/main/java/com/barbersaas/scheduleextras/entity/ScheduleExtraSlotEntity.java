package com.barbersaas.scheduleextras.entity;

import com.barbersaas.barberschedules.entity.BarberScheduleEntity;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "schedule_extra_slots", uniqueConstraints = @UniqueConstraint(
        name = "uk_schedule_extra_slot", columnNames = {"barber_schedule_id", "slot_date_time"}))
public class ScheduleExtraSlotEntity {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "barber_schedule_id", nullable = false)
    private BarberScheduleEntity barberSchedule;
    @Column(name = "slot_date_time", nullable = false)
    private LocalDateTime slotDateTime;
    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes = 30;
    @Column(nullable = false)
    private LocalDateTime createdAt;

    protected ScheduleExtraSlotEntity() {}
    public ScheduleExtraSlotEntity(BarberScheduleEntity schedule, LocalDateTime dateTime) {
        this(schedule, dateTime, 30);
    }
    public ScheduleExtraSlotEntity(BarberScheduleEntity schedule, LocalDateTime dateTime, int durationMinutes) {
        this.barberSchedule = schedule;
        this.slotDateTime = dateTime;
        this.durationMinutes = durationMinutes;
        this.createdAt = LocalDateTime.now();
    }
    public UUID getId() { return id; }
    public LocalDateTime getSlotDateTime() { return slotDateTime; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public int getDurationMinutes() { return durationMinutes; }
}
