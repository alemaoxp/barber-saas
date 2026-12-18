package com.barbersaas.customeraccess.service;

import java.util.UUID;

public record IssuedCustomerAccessSession(UUID sessionId, UUID customerId, UUID barbershopId, String rawToken) {
    public boolean isNewSession() {
        return rawToken != null;
    }
}
