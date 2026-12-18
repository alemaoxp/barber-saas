package com.barbersaas.customeraccess.controller;

import com.barbersaas.auth.AdminPrincipal;
import com.barbersaas.customeraccess.dto.CustomerAccessRecoveryLinkResponse;
import com.barbersaas.customeraccess.dto.CustomerAppointmentForRecoveryResponse;
import com.barbersaas.customeraccess.dto.IssueCustomerAccessRecoveryRequest;
import com.barbersaas.customeraccess.dto.RedeemCustomerAccessRecoveryRequest;
import com.barbersaas.customeraccess.service.CustomerAccessCookie;
import com.barbersaas.customeraccess.service.CustomerAccessRecoveryService;
import com.barbersaas.customeraccess.service.IssuedCustomerAccessSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class CustomerAccessRecoveryController {
    private final CustomerAccessRecoveryService recovery;
    private final CustomerAccessCookie cookie;

    public CustomerAccessRecoveryController(CustomerAccessRecoveryService recovery, CustomerAccessCookie cookie) {
        this.recovery = recovery;
        this.cookie = cookie;
    }

    @GetMapping("/api/v1/barbers/{barberId}/customers/{customerId}/appointments")
    public List<CustomerAppointmentForRecoveryResponse> appointmentsForRecovery(
            @PathVariable UUID barberId,
            @PathVariable UUID customerId,
            @AuthenticationPrincipal AdminPrincipal principal) {
        return recovery.appointmentsForRecovery(barberId, principal.barbershopId(), customerId);
    }

    @PostMapping("/api/v1/barbers/{barberId}/customers/{customerId}/access-recovery")
    public ResponseEntity<CustomerAccessRecoveryLinkResponse> issueRecoveryLink(
            @PathVariable UUID barberId,
            @PathVariable UUID customerId,
            @Valid @RequestBody IssueCustomerAccessRecoveryRequest request,
            @AuthenticationPrincipal AdminPrincipal principal) {
        return ResponseEntity.ok(recovery.issueLink(
                barberId,
                principal.barbershopId(),
                principal.user().getId(),
                customerId,
                request.appointmentIds()));
    }

    @PostMapping("/api/public/customer-access/recovery/redeem")
    public ResponseEntity<Void> redeem(@Valid @RequestBody RedeemCustomerAccessRecoveryRequest request) {
        IssuedCustomerAccessSession issued = recovery.redeem(request.token());
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie.issue(issued.rawToken()))
                .build();
    }
}
