package com.barbersaas.push.service;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.customers.entity.CustomerEntity;
import com.barbersaas.push.entity.PushSubscriptionEntity;
import com.barbersaas.push.enums.ReminderDeliveryStatus;
import com.barbersaas.push.enums.ReminderKind;
import com.barbersaas.push.repository.PushSubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppointmentReminderServiceTest {

    private static final UUID CUSTOMER_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID SUBSCRIPTION_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID DELIVERY_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-10-08T12:00:00Z"), ZoneOffset.UTC);

    private final AppointmentRepository appointments = mock(AppointmentRepository.class);
    private final PushSubscriptionRepository subscriptions = mock(PushSubscriptionRepository.class);
    private final ReminderClaimService claims = mock(ReminderClaimService.class);
    private final WebPushService webPush = mock(WebPushService.class);
    private final AppointmentReminderService service = new AppointmentReminderService(
            appointments, subscriptions, claims, webPush, CLOCK);

    @Test
    void sends24HourReminderInsideSaoPauloWindow() {
        AppointmentEntity appointment = appointment(
                "40000000-0000-0000-0000-000000000001",
                LocalDateTime.of(2026, 10, 9, 8, 30), AppointmentStatus.SCHEDULED);
        fixture(List.of(appointment));

        service.processDue();

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(webPush).sendAppointmentReminder(any(PushSubscriptionEntity.class), payload.capture());
        assertTrue(payload.getValue().contains("Seu horário é amanhã!"));
        assertTrue(payload.getValue().contains("amanhã, às 08:30"));
        assertTrue(payload.getValue().contains("\"appointmentId\":\"" + appointment.getId() + "\""));
        assertTrue(payload.getValue().contains("\"reminderKind\":\"H24\""));
        assertFalse(payload.getValue().contains("availableSlotId"));
        assertFalse(payload.getValue().contains("availabilityInterestId"));
        verify(claims).claim(appointment.getId(), appointment.getAppointmentDateTime(),
                ReminderKind.H24, ReminderClaimService.fingerprint("https://push.example.test/device"));
        verify(claims).complete(DELIVERY_ID, ReminderDeliveryStatus.ACCEPTED, "HTTP 201");
        verify(appointments).findByStatusAndAppointmentDateTimeBetween(
                AppointmentStatus.SCHEDULED,
                LocalDateTime.of(2026, 10, 9, 8, 0),
                LocalDateTime.of(2026, 10, 9, 9, 0));
        verify(subscriptions).findAllForReminderAppointment(eq(appointment.getId()),
                eq(LocalDateTime.of(2026, 10, 8, 9, 0)));
    }

    @Test
    void sendsTwoHourReminderInsideSaoPauloWindow() {
        AppointmentEntity appointment = appointment(
                "40000000-0000-0000-0000-000000000002",
                LocalDateTime.of(2026, 10, 8, 10, 30), AppointmentStatus.SCHEDULED);
        fixture(List.of(appointment));

        service.processDue();

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(webPush).sendAppointmentReminder(any(PushSubscriptionEntity.class), payload.capture());
        assertTrue(payload.getValue().contains("Seu horário está chegando!"));
        assertTrue(payload.getValue().contains("começa em 2 horas, às 10:30"));
        assertTrue(payload.getValue().contains("\"appointmentId\":\"" + appointment.getId() + "\""));
        assertTrue(payload.getValue().contains("\"reminderKind\":\"H2\""));
        verify(claims).claim(appointment.getId(), appointment.getAppointmentDateTime(),
                ReminderKind.H2, ReminderClaimService.fingerprint("https://push.example.test/device"));
        verify(appointments).findByStatusAndAppointmentDateTimeBetween(
                AppointmentStatus.SCHEDULED,
                LocalDateTime.of(2026, 10, 8, 10, 0),
                LocalDateTime.of(2026, 10, 8, 11, 0));
        verify(subscriptions).findAllForReminderAppointment(eq(appointment.getId()),
                eq(LocalDateTime.of(2026, 10, 8, 9, 0)));
    }

    @Test
    void doesNotSendCanceledCompletedNoShowOrRescheduledAppointments() {
        AppointmentEntity canceled = appointment(
                "40000000-0000-0000-0000-000000000003",
                LocalDateTime.of(2026, 10, 9, 8, 30), AppointmentStatus.CANCELED);
        AppointmentEntity rescheduled = appointment(
                "40000000-0000-0000-0000-000000000004",
                LocalDateTime.of(2026, 10, 9, 8, 40), AppointmentStatus.SCHEDULED);
        AppointmentEntity completed = appointment(
                "40000000-0000-0000-0000-000000000010",
                LocalDateTime.of(2026, 10, 9, 8, 45), AppointmentStatus.COMPLETED);
        AppointmentEntity noShow = appointment(
                "40000000-0000-0000-0000-000000000011",
                LocalDateTime.of(2026, 10, 9, 8, 50), AppointmentStatus.NO_SHOW);
        fixture(List.of(canceled, rescheduled, completed, noShow));
        when(claims.claim(eq(rescheduled.getId()), eq(rescheduled.getAppointmentDateTime()),
                eq(ReminderKind.H24), anyString())).thenReturn(Optional.empty());

        service.processDue();

        verify(subscriptions, times(1)).findAllForReminderAppointment(eq(rescheduled.getId()), any());
        verify(webPush, never()).sendAppointmentReminder(any(), anyString());
        verify(claims, never()).complete(any(), any(), anyString());
    }

    @Test
    void doesNotClaimOrSendWhenPushIsDisabled() {
        when(webPush.isEnabled()).thenReturn(false);

        service.processDue();

        verifyNoReminderWork();
    }

    @Test
    void doesNotSendBeforeTheReminderWindowOpens() {
        AppointmentEntity appointment = appointment(
                "40000000-0000-0000-0000-000000000009",
                LocalDateTime.of(2026, 10, 9, 9, 1), AppointmentStatus.SCHEDULED);
        fixture(List.of(appointment));

        service.processDue();

        verify(subscriptions, never()).findAllForReminderAppointment(any(), any());
        verify(claims, never()).claim(any(), any(), any(), anyString());
        verify(webPush, never()).sendAppointmentReminder(any(), anyString());
    }

    @Test
    void duplicateSchedulerRunAndRestartDoNotResendClaimedDelivery() {
        AppointmentEntity appointment = appointment(
                "40000000-0000-0000-0000-000000000005",
                LocalDateTime.of(2026, 10, 9, 8, 30), AppointmentStatus.SCHEDULED);
        fixture(List.of(appointment));
        when(claims.claim(any(), any(), any(), anyString()))
                .thenReturn(Optional.of(DELIVERY_ID), Optional.empty());

        service.processDue();
        service.processDue();

        verify(webPush, times(1)).sendAppointmentReminder(any(), anyString());
        verify(claims, times(2)).claim(any(), any(), any(), anyString());
    }

    @Test
    void eachAppointmentAndEachDeviceGetsAnIndependentDelivery() {
        AppointmentEntity first = appointment(
                "40000000-0000-0000-0000-000000000006",
                LocalDateTime.of(2026, 10, 9, 8, 20), AppointmentStatus.SCHEDULED);
        AppointmentEntity second = appointment(
                "40000000-0000-0000-0000-000000000007",
                LocalDateTime.of(2026, 10, 9, 8, 40), AppointmentStatus.SCHEDULED);
        PushSubscriptionEntity otherDevice = subscription(
                "https://push.example.test/other-device",
                "50000000-0000-0000-0000-000000000002");
        fixture(List.of(first, second));
        when(subscriptions.findAllForReminderAppointment(eq(first.getId()), any()))
                .thenReturn(List.of(subscription(), otherDevice));
        when(subscriptions.findAllForReminderAppointment(eq(second.getId()), any()))
                .thenReturn(List.of(subscription(), otherDevice));
        when(claims.claim(any(), any(), any(), anyString()))
                .thenReturn(Optional.of(DELIVERY_ID));

        service.processDue();

        verify(webPush, times(4)).sendAppointmentReminder(any(), anyString());
        verify(claims, times(4)).claim(any(), any(), any(), anyString());
        verify(claims, times(4)).complete(eq(DELIVERY_ID), eq(ReminderDeliveryStatus.ACCEPTED), eq("HTTP 201"));
    }

    @Test
    void failedDeliveryDoesNotPreventLaterSubscriptionFromBeingProcessed() {
        AppointmentEntity appointment = appointment(
                "40000000-0000-0000-0000-000000000008",
                LocalDateTime.of(2026, 10, 9, 8, 30), AppointmentStatus.SCHEDULED);
        PushSubscriptionEntity otherDevice = subscription(
                "https://push.example.test/other-device-2",
                "50000000-0000-0000-0000-000000000003");
        fixture(List.of(appointment));
        when(subscriptions.findAllForReminderAppointment(eq(appointment.getId()), any()))
                .thenReturn(List.of(subscription(), otherDevice));
        when(claims.claim(any(), any(), any(), anyString()))
                .thenReturn(Optional.of(DELIVERY_ID), Optional.of(UUID.randomUUID()));
        when(webPush.sendAppointmentReminder(any(), anyString()))
                .thenThrow(new IllegalStateException("transport failure"))
                .thenReturn(new ReminderDeliveryResult(ReminderDeliveryStatus.ACCEPTED, "HTTP 201"));

        service.processDue();

        verify(webPush, times(2)).sendAppointmentReminder(any(), anyString());
        verify(claims).complete(DELIVERY_ID, ReminderDeliveryStatus.UNKNOWN, "IllegalStateException");
    }

    private void fixture(List<AppointmentEntity> dueAppointments) {
        when(webPush.isEnabled()).thenReturn(true);
        when(appointments.findByStatusAndAppointmentDateTimeBetween(
                eq(AppointmentStatus.SCHEDULED), any(), any()))
                .thenAnswer(invocation -> {
                    LocalDateTime start = invocation.getArgument(1);
                    LocalDateTime end = invocation.getArgument(2);
                    return dueAppointments.stream()
                            .filter(item -> !item.getAppointmentDateTime().isBefore(start)
                                    && !item.getAppointmentDateTime().isAfter(end))
                            .toList();
                });
        when(subscriptions.findAllForReminderAppointment(any(), any())).thenReturn(List.of(subscription()));
        when(appointments.existsByIdAndStatusAndAppointmentDateTime(
                any(), eq(AppointmentStatus.SCHEDULED), any())).thenReturn(true);
        when(claims.claim(any(), any(), any(), anyString())).thenReturn(Optional.of(DELIVERY_ID));
        when(webPush.sendAppointmentReminder(any(), anyString()))
                .thenReturn(new ReminderDeliveryResult(ReminderDeliveryStatus.ACCEPTED, "HTTP 201"));
    }

    private void verifyNoReminderWork() {
        verify(appointments, never()).findByStatusAndAppointmentDateTimeBetween(any(), any(), any());
        verify(subscriptions, never()).findAllForReminderAppointment(any(), any());
        verify(claims, never()).claim(any(), any(), any(), anyString());
        verify(webPush, never()).sendAppointmentReminder(any(), anyString());
    }

    private static AppointmentEntity appointment(String id, LocalDateTime dateTime, AppointmentStatus status) {
        CustomerEntity customer = new CustomerEntity("Teste", "(11) 90000-0000", null, null, null, true);
        ReflectionTestUtils.setField(customer, "id", CUSTOMER_ID);
        AppointmentEntity appointment = new AppointmentEntity(
                customer, null, List.of(), BigDecimal.ZERO, dateTime, status, null);
        ReflectionTestUtils.setField(appointment, "id", UUID.fromString(id));
        return appointment;
    }

    private static PushSubscriptionEntity subscription() {
        return subscription("https://push.example.test/device", SUBSCRIPTION_ID.toString());
    }

    private static PushSubscriptionEntity subscription(String endpoint, String id) {
        CustomerEntity customer = new CustomerEntity("Teste", "(11) 90000-0000", null, null, null, true);
        ReflectionTestUtils.setField(customer, "id", CUSTOMER_ID);
        PushSubscriptionEntity subscription = new PushSubscriptionEntity(customer, endpoint, "key", "auth");
        subscription.setId(UUID.fromString(id));
        return subscription;
    }
}
