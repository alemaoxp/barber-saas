package com.barbersaas.scheduleblock.dto;

import java.time.LocalDateTime;
import java.util.UUID;

public record DateAdjustmentItem(UUID id, LocalDateTime startDateTime, LocalDateTime endDateTime,
        String description) {}
