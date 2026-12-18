package com.barbersaas.scheduleblock.controller;

import com.barbersaas.scheduleblock.dto.DateAdjustmentPreviewResponse;
import com.barbersaas.scheduleblock.dto.RevertDateAdjustmentsRequest;
import com.barbersaas.scheduleblock.dto.ScheduleBlockResponse;
import com.barbersaas.scheduleblock.service.ScheduleBlockService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/barbers/{barberId}/schedule-adjustments")
public class DateScheduleAdjustmentController {
    private final ScheduleBlockService service;
    public DateScheduleAdjustmentController(ScheduleBlockService service) { this.service = service; }

    @GetMapping("/{date}")
    public DateAdjustmentPreviewResponse preview(@PathVariable UUID barberId, @PathVariable LocalDate date) {
        return service.previewDateAdjustments(barberId, date);
    }

    @PostMapping("/{date}/close-day")
    public ResponseEntity<ScheduleBlockResponse> closeDay(@PathVariable UUID barberId, @PathVariable LocalDate date) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.closeDay(barberId, date));
    }

    @PostMapping("/{date}/revert")
    public ResponseEntity<Void> revert(@PathVariable UUID barberId, @PathVariable LocalDate date,
            @RequestBody RevertDateAdjustmentsRequest request) {
        service.revertDateAdjustments(barberId, date, request);
        return ResponseEntity.noContent().build();
    }
}
