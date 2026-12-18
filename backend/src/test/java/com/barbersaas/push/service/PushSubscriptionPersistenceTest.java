package com.barbersaas.push.service;

import com.barbersaas.customers.entity.CustomerEntity;
import com.barbersaas.customers.repository.CustomerRepository;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.push.dto.PushSubscriptionRequest;
import com.barbersaas.push.entity.PushSubscriptionEntity;
import com.barbersaas.push.repository.PushSubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PushSubscriptionPersistenceTest {
    private static final UUID CUSTOMER_A = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID CUSTOMER_B = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID SESSION_A1 = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID SESSION_A2 = UUID.fromString("30000000-0000-0000-0000-000000000002");
    private static final UUID SESSION_B = UUID.fromString("30000000-0000-0000-0000-000000000003");
    private static final UUID APPOINTMENT_A = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID INTEREST_A = UUID.fromString("50000000-0000-0000-0000-000000000001");
    private static final UUID SLOT_A = UUID.fromString("60000000-0000-0000-0000-000000000001");

    @Mock private PushSubscriptionRepository subscriptions;
    @Mock private CustomerRepository customers;
    private WebPushService service;
    private CustomerEntity customerA;
    private CustomerEntity customerB;

    @BeforeEach
    void setUp() {
        PushProperties properties = new PushProperties();
        properties.setEnabled(true);
        properties.setVapidPublicKey("public");
        properties.setVapidPrivateKey("private");
        properties.setVapidSubject("mailto:test@example.com");
        service = new WebPushService(properties, subscriptions, customers);
        customerA = customer(CUSTOMER_A);
        customerB = customer(CUSTOMER_B);
    }

    @Test
    void registersMultipleDevicesAndUpdatesEndpointOnlyWithinTheSameSession() {
        when(customers.findById(CUSTOMER_A)).thenReturn(Optional.of(customerA));
        when(subscriptions.upsertForSession(any(), eq(CUSTOMER_A), any(), any(), any(), any(), any())).thenReturn(1);
        service.save(request("https://push.example.test/a", "key-a", "auth-a"), CUSTOMER_A, SESSION_A1);
        service.save(request("https://push.example.test/b", "key-b", "auth-b"), CUSTOMER_A, SESSION_A2);
        service.save(request("https://push.example.test/a", "key-a2", "auth-a2"), CUSTOMER_A, SESSION_A1);

        verify(subscriptions).upsertForSession(any(), eq(CUSTOMER_A), eq(SESSION_A1),
                eq("https://push.example.test/a"), eq("key-a2"), eq("auth-a2"), any());
        verify(subscriptions).upsertForSession(any(), eq(CUSTOMER_A), eq(SESSION_A2), any(), any(), any(), any());
    }

    @Test
    void rejectsAnEndpointOwnedByAnotherCustomerOrSession() {
        when(customers.findById(CUSTOMER_B)).thenReturn(Optional.of(customerB));
        when(subscriptions.upsertForSession(any(), eq(CUSTOMER_B), eq(SESSION_B), any(), any(), any(), any())).thenReturn(0);
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.save(request("https://push.example.test/a", "key", "auth"), CUSTOMER_B, SESSION_B));
        assertEquals("Subscription Web Push já está associada a outra sessão.", exception.getMessage());
    }

    @Test
    void rejectsMissingCustomerOrSessionBeforePersisting() {
        UUID unknown = UUID.randomUUID();
        when(customers.findById(unknown)).thenReturn(Optional.empty());
        assertThrows(BusinessException.class,
                () -> service.save(request("https://push.example.test/a", "key", "auth"), unknown, SESSION_A1));
        assertThrows(BusinessException.class,
                () -> service.save(request("https://push.example.test/a", "key", "auth"), CUSTOMER_A, null));
        verify(subscriptions, never()).upsertForSession(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void sendsEveryInterestOnlyToSubscriptionsGrantedTheAppointment() {
        PushSubscriptionEntity first = subscription(CUSTOMER_A, SESSION_A1, "https://push.example.test/a");
        PushSubscriptionEntity second = subscription(CUSTOMER_A, SESSION_A2, "https://push.example.test/b");
        when(subscriptions.findAllForAppointment(eq(APPOINTMENT_A), any())).thenReturn(List.of(first, second));
        List<String> payloads = new ArrayList<>();
        WebPushService delivery = new WebPushService(enabledProperties(), subscriptions, customers,
                (target, payload) -> { payloads.add(payload); return new WebPushService.ProviderResponse(201); });

        delivery.sendAvailabilityNotification(APPOINTMENT_A, INTEREST_A, SLOT_A);
        UUID secondInterest = UUID.randomUUID();
        delivery.sendAvailabilityNotification(APPOINTMENT_A, secondInterest, SLOT_A);

        assertEquals(4, payloads.size());
        verify(subscriptions, org.mockito.Mockito.times(2)).findAllForAppointment(eq(APPOINTMENT_A), any());
    }

    @Test
    void removesOnlyTheSessionSubscriptionRejectedAsGoneAndKeepsProcessingTheOther() {
        PushSubscriptionEntity first = subscription(CUSTOMER_A, SESSION_A1, "https://push.example.test/a");
        PushSubscriptionEntity second = subscription(CUSTOMER_A, SESSION_A2, "https://push.example.test/b");
        when(subscriptions.findAllForAppointment(eq(APPOINTMENT_A), any())).thenReturn(List.of(first, second));
        WebPushService delivery = new WebPushService(enabledProperties(), subscriptions, customers,
                (target, payload) -> target.endpoint().endsWith("/a")
                        ? new WebPushService.ProviderResponse(410)
                        : new WebPushService.ProviderResponse(201));

        delivery.sendAvailabilityNotification(APPOINTMENT_A, INTEREST_A, SLOT_A);

        verify(subscriptions).deleteById(first.getId());
        verify(subscriptions, never()).deleteById(second.getId());
    }

    @Test
    void rejectsUnknownCustomerWithoutPersisting() {
        when(customers.findById(CUSTOMER_B)).thenReturn(Optional.empty());
        assertThrows(BusinessException.class,
                () -> service.save(request("https://push.example.test/a", "key", "auth"), CUSTOMER_B, SESSION_B));
        verify(subscriptions, never()).upsertForSession(any(), any(), any(), any(), any(), any(), any());
    }

    private PushSubscriptionRequest request(String endpoint, String p256dh, String auth) {
        return new PushSubscriptionRequest(endpoint, p256dh, auth);
    }

    private PushProperties enabledProperties() {
        PushProperties properties = new PushProperties();
        properties.setEnabled(true);
        properties.setVapidPublicKey("public");
        properties.setVapidPrivateKey("private");
        properties.setVapidSubject("mailto:test@example.com");
        return properties;
    }

    private PushSubscriptionEntity subscription(UUID customerId, UUID sessionId, String endpoint) {
        PushSubscriptionEntity entity = new PushSubscriptionEntity(customer(customerId), endpoint, "key", "auth");
        entity.setId(UUID.nameUUIDFromBytes(endpoint.getBytes()));
        entity.setAccessSessionId(sessionId);
        return entity;
    }

    private CustomerEntity customer(UUID id) {
        CustomerEntity customer = new CustomerEntity();
        org.springframework.test.util.ReflectionTestUtils.setField(customer, "id", id);
        return customer;
    }
}
