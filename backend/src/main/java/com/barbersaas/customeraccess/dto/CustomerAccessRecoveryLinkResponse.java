package com.barbersaas.customeraccess.dto;

import java.time.LocalDateTime;

public record CustomerAccessRecoveryLinkResponse(String link, LocalDateTime expiresAt) {
}
