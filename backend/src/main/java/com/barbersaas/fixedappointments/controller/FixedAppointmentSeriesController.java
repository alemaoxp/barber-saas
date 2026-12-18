package com.barbersaas.fixedappointments.controller;

import com.barbersaas.auth.AdminPrincipal;
import com.barbersaas.fixedappointments.dto.FixedAppointmentActionRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentOverrideRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesEditRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesConfirmRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentPreviewResponse;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesResponse;
import com.barbersaas.fixedappointments.service.FixedAppointmentSeriesService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/fixed-appointments")
public class FixedAppointmentSeriesController {
    private final FixedAppointmentSeriesService service;

    public FixedAppointmentSeriesController(FixedAppointmentSeriesService service) {
        this.service = service;
    }

    @GetMapping
    public List<FixedAppointmentSeriesResponse> list(@AuthenticationPrincipal AdminPrincipal principal) {
        return service.list(principal.barbershopId());
    }

    @PostMapping
    public ResponseEntity<FixedAppointmentSeriesResponse> create(
            @AuthenticationPrincipal AdminPrincipal principal,
            @Valid @RequestBody FixedAppointmentSeriesRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(principal.barbershopId(), request));
    }

    @GetMapping("/{seriesId}")
    public FixedAppointmentSeriesResponse get(@AuthenticationPrincipal AdminPrincipal principal,
                                               @PathVariable UUID seriesId) {
        return service.get(principal.barbershopId(), seriesId);
    }

    @PostMapping("/{seriesId}/edits/preview")
    public FixedAppointmentPreviewResponse previewEdit(@AuthenticationPrincipal AdminPrincipal principal,
            @PathVariable UUID seriesId, @Valid @RequestBody FixedAppointmentSeriesEditRequest request) {
        return service.previewEdit(principal.barbershopId(), seriesId, request);
    }

    @PostMapping("/{seriesId}/edits/confirm")
    public FixedAppointmentSeriesResponse confirmEdit(@AuthenticationPrincipal AdminPrincipal principal,
            @PathVariable UUID seriesId, @Valid @RequestBody FixedAppointmentSeriesConfirmRequest request) {
        return service.confirmEdit(principal.barbershopId(), seriesId, request);
    }

    @PostMapping("/{seriesId}/pause")
    public FixedAppointmentSeriesResponse pause(@AuthenticationPrincipal AdminPrincipal principal,
                                                 @PathVariable UUID seriesId,
                                                 @Valid @RequestBody FixedAppointmentActionRequest request) {
        return service.pause(principal.barbershopId(), seriesId, request);
    }

    @PostMapping("/{seriesId}/resume")
    public FixedAppointmentSeriesResponse resume(@AuthenticationPrincipal AdminPrincipal principal,
                                                  @PathVariable UUID seriesId,
                                                  @Valid @RequestBody FixedAppointmentActionRequest request) {
        return service.resume(principal.barbershopId(), seriesId, request);
    }

    @PostMapping("/{seriesId}/end")
    public FixedAppointmentSeriesResponse end(@AuthenticationPrincipal AdminPrincipal principal,
                                               @PathVariable UUID seriesId,
                                               @Valid @RequestBody FixedAppointmentActionRequest request) {
        return service.end(principal.barbershopId(), seriesId, request);
    }

    @DeleteMapping("/{seriesId}/occurrences/{date}")
    public ResponseEntity<Void> skip(@AuthenticationPrincipal AdminPrincipal principal,
                                     @PathVariable UUID seriesId,
                                     @PathVariable LocalDate date) {
        service.skipOccurrence(principal.barbershopId(), seriesId, date);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{seriesId}/occurrences/{date}")
    public FixedAppointmentSeriesResponse override(@AuthenticationPrincipal AdminPrincipal principal,
                                                   @PathVariable UUID seriesId,
                                                   @PathVariable LocalDate date,
                                                   @Valid @RequestBody FixedAppointmentOverrideRequest request) {
        return service.overrideOccurrence(principal.barbershopId(), seriesId, date, request);
    }
}
