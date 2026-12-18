package com.barbersaas.scheduleblock.dto;

import java.time.LocalDate;
import java.util.List;

public record DateAdjustmentPreviewResponse(LocalDate date, List<DateAdjustmentItem> removableExtras,
        List<DateAdjustmentItem> preservedExtras, List<DateAdjustmentItem> removableDateBlocks,
        List<DateAdjustmentItem> preservedBlocks,
        int scheduledAppointmentCount) {}
