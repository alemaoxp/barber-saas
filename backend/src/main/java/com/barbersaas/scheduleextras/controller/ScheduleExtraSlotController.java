package com.barbersaas.scheduleextras.controller;

import com.barbersaas.scheduleextras.dto.*;
import com.barbersaas.scheduleextras.service.ScheduleExtraSlotService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/barbers/{barberId}/schedule-extra-slots")
public class ScheduleExtraSlotController {
    private final ScheduleExtraSlotService service;
    public ScheduleExtraSlotController(ScheduleExtraSlotService service) { this.service = service; }
    @GetMapping public List<ScheduleExtraSlotResponse> list(@PathVariable UUID barberId, @RequestParam LocalDate date) {
        return service.list(barberId, date);
    }
    @PostMapping public ResponseEntity<ScheduleExtraSlotResponse> create(@PathVariable UUID barberId,
            @Valid @RequestBody ScheduleExtraSlotRequest request) {
        return ResponseEntity.status(201).body(service.create(barberId, request));
    }
    @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable UUID barberId, @PathVariable UUID id) {
        service.delete(barberId, id); return ResponseEntity.noContent().build();
    }
}
