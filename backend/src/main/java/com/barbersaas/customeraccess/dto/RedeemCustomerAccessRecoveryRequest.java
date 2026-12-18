package com.barbersaas.customeraccess.dto;

import jakarta.validation.constraints.NotBlank;

public record RedeemCustomerAccessRecoveryRequest(@NotBlank String token) {
}
