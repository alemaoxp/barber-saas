package com.barbersaas.scheduleextras.dto;
import java.time.LocalDateTime;
import java.util.UUID;
public record ScheduleExtraSlotResponse(UUID id, LocalDateTime dateTime, LocalDateTime createdAt, int durationMinutes) {}
