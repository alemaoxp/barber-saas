package com.barbersaas.push.service;

import com.barbersaas.push.enums.ReminderDeliveryStatus;

public record ReminderDeliveryResult(ReminderDeliveryStatus status, String diagnostic) {
}
