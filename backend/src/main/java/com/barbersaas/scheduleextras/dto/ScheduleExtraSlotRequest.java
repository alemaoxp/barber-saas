package com.barbersaas.scheduleextras.dto;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
public record ScheduleExtraSlotRequest(@NotNull LocalDateTime dateTime) {}
