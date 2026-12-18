package com.barbersaas.scheduleextras.repository;

import com.barbersaas.scheduleextras.entity.ScheduleExtraSlotEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ScheduleExtraSlotRepository extends JpaRepository<ScheduleExtraSlotEntity, UUID> {
    List<ScheduleExtraSlotEntity> findByBarberScheduleIdAndSlotDateTimeBetweenOrderBySlotDateTime(
            UUID barberScheduleId, LocalDateTime start, LocalDateTime end);
    List<ScheduleExtraSlotEntity> findByBarberScheduleBarberIdAndSlotDateTimeBetweenOrderBySlotDateTime(
            UUID barberId, LocalDateTime start, LocalDateTime end);
    boolean existsByBarberScheduleBarberIdAndSlotDateTime(UUID barberId, LocalDateTime dateTime);
    Optional<ScheduleExtraSlotEntity> findByIdAndBarberScheduleBarberId(UUID id, UUID barberId);
}
