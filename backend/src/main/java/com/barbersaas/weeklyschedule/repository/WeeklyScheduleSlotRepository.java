package com.barbersaas.weeklyschedule.repository;

import com.barbersaas.weeklyschedule.entity.WeeklyScheduleSlotEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalTime;
import java.util.List;
import java.util.Collection;
import java.util.UUID;

public interface WeeklyScheduleSlotRepository extends JpaRepository<WeeklyScheduleSlotEntity, UUID> {
    List<WeeklyScheduleSlotEntity> findByWeeklyScheduleIdOrderBySlotTime(UUID weeklyScheduleId);
    @EntityGraph(attributePaths = "weeklySchedule")
    List<WeeklyScheduleSlotEntity> findByWeeklyScheduleIdIn(Collection<UUID> weeklyScheduleIds);
    boolean existsByWeeklyScheduleIdAndSlotTime(UUID weeklyScheduleId, LocalTime slotTime);
    void deleteByWeeklyScheduleId(UUID weeklyScheduleId);
}
