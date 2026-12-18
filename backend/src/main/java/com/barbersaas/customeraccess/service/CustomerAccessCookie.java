package com.barbersaas.customeraccess.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class CustomerAccessCookie {
    public static final String NAME = "barber_customer_access";

    private final boolean secure;

    public CustomerAccessCookie(@Value("${app.customer-access.cookie-secure:false}") boolean secure) {
        this.secure = secure;
    }

    public String issue(String rawToken) {
        return base(rawToken).maxAge(Duration.ofDays(365)).build().toString();
    }

    public String clear() {
        return base("").maxAge(Duration.ZERO).build().toString();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/");
    }
}
