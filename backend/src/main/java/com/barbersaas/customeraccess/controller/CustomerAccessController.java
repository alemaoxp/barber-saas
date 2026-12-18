package com.barbersaas.customeraccess.controller;

import com.barbersaas.customeraccess.service.CustomerAccessCookie;
import com.barbersaas.customeraccess.service.CustomerAccessSessionService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public/customer-access")
public class CustomerAccessController {
    private final CustomerAccessSessionService sessions;
    private final CustomerAccessCookie cookie;

    public CustomerAccessController(CustomerAccessSessionService sessions, CustomerAccessCookie cookie) {
        this.sessions = sessions;
        this.cookie = cookie;
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = CustomerAccessCookie.NAME, required = false) String rawToken) {
        sessions.revokeAnywhere(rawToken);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie.clear()).build();
    }
}
