package com.barbersaas.weeklyschedule.entity;

import jakarta.persistence.*;
import java.time.LocalTime;
import java.util.UUID;

@Entity
@Table(name = "weekly_schedule_slots", uniqueConstraints = @UniqueConstraint(
        name = "uk_weekly_schedule_slot", columnNames = {"weekly_schedule_id", "slot_time"}))
public class WeeklyScheduleSlotEntity {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "weekly_schedule_id", nullable = false)
    private WeeklyScheduleEntity weeklySchedule;
    @Column(name = "slot_time", nullable = false)
    private LocalTime slotTime;

    protected WeeklyScheduleSlotEntity() {}
    public WeeklyScheduleSlotEntity(WeeklyScheduleEntity schedule, LocalTime slotTime) {
        this.weeklySchedule = schedule;
        this.slotTime = slotTime;
    }
    public UUID getId() { return id; }
    public WeeklyScheduleEntity getWeeklySchedule() { return weeklySchedule; }
    public LocalTime getSlotTime() { return slotTime; }
}
