package com.barbersaas.appointments.controller;

import com.barbersaas.appointments.dto.AppointmentResponse;
import com.barbersaas.appointments.dto.CreatePublicAppointmentRequest;
import com.barbersaas.appointments.dto.PublicAppointmentResponse;
import jakarta.validation.constraints.NotNull;
import com.barbersaas.appointments.service.PublicAppointmentCreationResult;
import com.barbersaas.appointments.service.PublicAppointmentService;
import com.barbersaas.customeraccess.service.CustomerAccessCookie;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;
import java.util.List;

@RestController
@RequestMapping("/api/public/appointments")
public class PublicAppointmentController {

    private final PublicAppointmentService publicAppointmentService;
    private final CustomerAccessCookie customerAccessCookie;

    public PublicAppointmentController(
            PublicAppointmentService publicAppointmentService,
            CustomerAccessCookie customerAccessCookie) {
        this.publicAppointmentService = publicAppointmentService;
        this.customerAccessCookie = customerAccessCookie;
    }

    @PostMapping
    public ResponseEntity<PublicAppointmentResponse> createAppointment(
            @RequestParam UUID barberId,
            @Valid @RequestBody CreatePublicAppointmentRequest request,
            @CookieValue(name = CustomerAccessCookie.NAME, required = false) String sessionToken) {
        PublicAppointmentCreationResult result = publicAppointmentService.createPublicAppointment(
                barberId, request, sessionToken);
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CREATED);
        if (result.newSessionToken() != null) {
            response.header(HttpHeaders.SET_COOKIE, customerAccessCookie.issue(result.newSessionToken()));
        }
        return response.body(result.appointment());
    }

    @GetMapping
    public List<PublicAppointmentResponse> findAppointments(
            @RequestParam UUID barberId,
            @RequestParam(required = false) String phone,
            @CookieValue(name = CustomerAccessCookie.NAME, required = false) String sessionToken) {
        return publicAppointmentService.findPublicAppointments(barberId, sessionToken);
    }

    @DeleteMapping("/{appointmentId}")
    public ResponseEntity<Void> cancelAppointment(
            @RequestParam UUID barberId,
            @PathVariable UUID appointmentId,
            @CookieValue(name = CustomerAccessCookie.NAME, required = false) String sessionToken) {
        publicAppointmentService.cancelPublicAppointment(barberId, appointmentId, sessionToken);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{appointmentId}/reminder-consent")
    public ResponseEntity<Void> setReminderConsent(
            @RequestParam UUID barberId,
            @PathVariable UUID appointmentId,
            @CookieValue(name = CustomerAccessCookie.NAME, required = false) String sessionToken,
            @Valid @RequestBody ReminderConsentRequest request) {
        publicAppointmentService.setReminderConsent(barberId, appointmentId, sessionToken, request.enabled());
        return ResponseEntity.noContent().build();
    }

    public record ReminderConsentRequest(@NotNull Boolean enabled) {}
}
