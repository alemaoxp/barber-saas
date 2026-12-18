package com.barbersaas.push.service;

import com.barbersaas.customers.repository.CustomerRepository;
import com.barbersaas.customers.entity.CustomerEntity;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.push.entity.PushSubscriptionEntity;
import com.barbersaas.push.repository.PushSubscriptionRepository;
import com.barbersaas.push.enums.ReminderDeliveryStatus;
import nl.martijndwars.webpush.Encoding;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;

class WebPushServiceTest {

    @Test
    void rejectsIncompleteVapidConfigurationWhenEnabled() {
        PushProperties properties = new PushProperties();
        properties.setEnabled(true);
        properties.setVapidPublicKey("public-key");
        properties.setVapidPrivateKey("private-key");
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new WebPushService(properties, Mockito.mock(PushSubscriptionRepository.class),
                        Mockito.mock(CustomerRepository.class)));

        assertEquals("Web Push habilitado, mas a configuração VAPID está incompleta.",
                exception.getMessage());
        assertTrue(!exception.getMessage().contains("public-key"));
        assertTrue(!exception.getMessage().contains("private-key"));
    }

    @Test
    void disabledPushDoesNotReadSubscriptions() {
        PushProperties properties = new PushProperties();
        PushSubscriptionRepository subscriptions = Mockito.mock(PushSubscriptionRepository.class);
        WebPushService service = new WebPushService(properties, subscriptions,
                Mockito.mock(CustomerRepository.class));

        assertThrows(BusinessException.class, service::publicKey);
        service.sendAvailabilityNotification(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        Mockito.verifyNoInteractions(subscriptions);
    }

    @Test
    void keepsPayloadEncodingAndInterestIdentity() {
        UUID firstInterest = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID secondInterest = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID slot = UUID.fromString("00000000-0000-0000-0000-000000000003");

        String firstPayload = WebPushService.availabilityPayload(firstInterest, slot);
        String secondPayload = WebPushService.availabilityPayload(secondInterest, slot);

        assertEquals(Encoding.AES128GCM, WebPushService.payloadEncoding());
        assertTrue(firstPayload.contains("\"availableSlotId\":\"" + slot + "\""));
        assertTrue(firstPayload.contains("\"availabilityInterestId\":\"" + firstInterest + "\""));
        assertTrue(secondPayload.contains("\"availabilityInterestId\":\"" + secondInterest + "\""));
        assertNotEquals(firstPayload, secondPayload);
    }

    @Test
    void exposesProviderRootCauseWithoutChangingDiagnosticFormat() {
        IOException exception = new IOException("transport failed",
                new IllegalStateException("invalid VAPID key pair"));

        assertEquals(
                "IOException: transport failed; root cause IllegalStateException: invalid VAPID key pair",
                WebPushService.diagnosticMessage(exception));
    }

    @Test
    void reminderAcceptsSuccessfulProviderResponseWithoutRemovingSubscription() {
        PushSubscriptionRepository subscriptions = Mockito.mock(PushSubscriptionRepository.class);
        WebPushService service = service(subscriptions, (target, payload) ->
                new WebPushService.ProviderResponse(201));

        ReminderDeliveryResult result = service.sendAppointmentReminder(subscription(), "{\"kind\":\"APPOINTMENT_REMINDER\"}");

        assertEquals(ReminderDeliveryStatus.ACCEPTED, result.status());
        assertEquals("HTTP 201", result.diagnostic());
        verify(subscriptions, never()).deleteById(Mockito.any());
    }

    @Test
    void reminderRemovesOnlySubscriptionRejectedAsGone() {
        PushSubscriptionRepository subscriptions = Mockito.mock(PushSubscriptionRepository.class);
        WebPushService service = service(subscriptions, (target, payload) ->
                new WebPushService.ProviderResponse(410));

        ReminderDeliveryResult result = service.sendAppointmentReminder(subscription(), "{}");

        assertEquals(ReminderDeliveryStatus.REJECTED, result.status());
        assertEquals("HTTP 410", result.diagnostic());
        verify(subscriptions).deleteById(subscription().getId());
    }

    @Test
    void reminderAlsoRemovesSubscriptionNotFoundByProvider() {
        PushSubscriptionRepository subscriptions = Mockito.mock(PushSubscriptionRepository.class);
        WebPushService service = service(subscriptions, (target, payload) ->
                new WebPushService.ProviderResponse(404));

        ReminderDeliveryResult result = service.sendAppointmentReminder(subscription(), "{}");

        assertEquals(ReminderDeliveryStatus.REJECTED, result.status());
        assertEquals("HTTP 404", result.diagnostic());
        verify(subscriptions).deleteById(subscription().getId());
    }

    @Test
    void reminderDoesNotRemoveSubscriptionForOtherProviderErrorsOrTransportFailures() {
        PushSubscriptionRepository subscriptions = Mockito.mock(PushSubscriptionRepository.class);
        WebPushService rejected = service(subscriptions, (target, payload) ->
                new WebPushService.ProviderResponse(403));
        WebPushService unknown = service(subscriptions, (target, payload) -> {
            throw new IOException("network failed");
        });

        assertEquals(ReminderDeliveryStatus.REJECTED,
                rejected.sendAppointmentReminder(subscription(), "{}").status());
        ReminderDeliveryResult result = unknown.sendAppointmentReminder(subscription(), "{}");
        assertEquals(ReminderDeliveryStatus.UNKNOWN, result.status());
        assertEquals("IOException", result.diagnostic());
        verify(subscriptions, never()).deleteById(Mockito.any());
    }

    @Test
    void reminderTimeoutIsRecordedAsUnknownWithoutRemovingOrExposingSubscription() {
        PushSubscriptionRepository subscriptions = Mockito.mock(PushSubscriptionRepository.class);
        WebPushService service = service(subscriptions, (target, payload) -> {
            throw new PushDeliveryTimeoutException(PushHttpTransport.ATTEMPT_TIMEOUT_MILLIS);
        });

        ReminderDeliveryResult result = service.sendAppointmentReminder(subscription(), "{}");

        assertEquals(ReminderDeliveryStatus.UNKNOWN, result.status());
        assertEquals("PushDeliveryTimeoutException", result.diagnostic());
        assertTrue(!result.diagnostic().contains(subscription().getEndpoint()));
        verify(subscriptions, never()).deleteById(Mockito.any());
    }

    private static WebPushService service(
            PushSubscriptionRepository subscriptions,
            WebPushService.PushDelivery delivery) {
        PushProperties properties = new PushProperties();
        properties.setEnabled(true);
        properties.setVapidPublicKey("public-key");
        properties.setVapidPrivateKey("private-key");
        properties.setVapidSubject("mailto:test@example.test");
        return new WebPushService(properties, subscriptions,
                Mockito.mock(CustomerRepository.class), delivery);
    }

    private static PushSubscriptionEntity subscription() {
        CustomerEntity customer = new CustomerEntity("Test", "000000000", null, null, null, true);
        ReflectionTestUtils.setField(customer, "id", UUID.fromString("10000000-0000-0000-0000-000000000001"));
        PushSubscriptionEntity subscription = new PushSubscriptionEntity(
                customer, "https://push.example.test/device", "p256dh", "auth");
        subscription.setId(UUID.fromString("20000000-0000-0000-0000-000000000001"));
        return subscription;
    }
}
