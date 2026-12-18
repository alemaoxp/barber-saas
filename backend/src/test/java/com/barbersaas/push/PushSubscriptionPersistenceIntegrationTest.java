package com.barbersaas.push;

import com.barbersaas.customers.repository.CustomerRepository;
import com.barbersaas.push.dto.PushSubscriptionRequest;
import com.barbersaas.push.entity.PushSubscriptionEntity;
import com.barbersaas.push.repository.PushSubscriptionRepository;
import com.barbersaas.push.service.PushProperties;
import com.barbersaas.push.service.WebPushService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("local")
class PushSubscriptionPersistenceIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CustomerRepository customers;

    @Autowired
    private PushSubscriptionRepository subscriptions;

    private UUID customerId;
    private UUID secondCustomerId;
    private UUID barbershopId;
    private UUID sessionId;
    private UUID secondSessionId;
    private UUID secondCustomerSessionId;
    private UUID barberId;
    private UUID appointmentId;
    private UUID secondAppointmentId;

    @BeforeEach
    void setUp() {
        customerId = UUID.randomUUID();
        secondCustomerId = UUID.randomUUID();
        barbershopId = jdbc.queryForObject("SELECT id FROM barbershops ORDER BY id LIMIT 1", UUID.class);
        insertCustomer(customerId, "Push Persistência A");
        insertCustomer(secondCustomerId, "Push Persistência B");
        sessionId = insertSession(customerId);
        secondSessionId = insertSession(customerId);
        secondCustomerSessionId = insertSession(secondCustomerId);
        barberId = UUID.randomUUID();
        appointmentId = UUID.randomUUID();
        secondAppointmentId = UUID.randomUUID();
        insertBarberAndAppointments();
        insertGrant(sessionId, appointmentId);
        insertGrant(secondSessionId, secondAppointmentId);
    }

    @AfterEach
    void tearDown() {
        jdbc.update("DELETE FROM push_subscriptions WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM push_subscriptions WHERE customer_id = ?", secondCustomerId);
        jdbc.update("DELETE FROM customer_access_session_appointments WHERE customer_id IN (?, ?)", customerId, secondCustomerId);
        jdbc.update("DELETE FROM customer_access_sessions WHERE customer_id IN (?, ?)", customerId, secondCustomerId);
        jdbc.update("DELETE FROM appointments WHERE id IN (?, ?)", appointmentId, secondAppointmentId);
        jdbc.update("DELETE FROM barbers WHERE id = ?", barberId);
        jdbc.update("DELETE FROM customers WHERE id = ?", customerId);
        jdbc.update("DELETE FROM customers WHERE id = ?", secondCustomerId);
    }

    @Test
    void postgresMigrationAndRepositorySurviveAServiceRestart() throws Exception {
        assertEquals("push_subscriptions", jdbc.queryForObject(
                "SELECT to_regclass('public.push_subscriptions')", String.class));
        assertEquals("ux_push_subscriptions_endpoint", jdbc.queryForObject(
                "SELECT to_regclass('public.ux_push_subscriptions_endpoint')", String.class));
        assertEquals("ix_push_subscriptions_customer_id", jdbc.queryForObject(
                "SELECT to_regclass('public.ix_push_subscriptions_customer_id')", String.class));
        assertEquals(2, jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM pg_constraint
                WHERE conrelid = 'public.push_subscriptions'::regclass
                  AND contype = 'f'
                """, Integer.class));

        PushProperties properties = enabledProperties();
        properties.setEnabled(true);
        WebPushService firstService = new WebPushService(properties, subscriptions, customers);
        firstService.save(new PushSubscriptionRequest(
                "https://push.example.test/restart", "key-v1", "auth-v1"), customerId, sessionId);
        LocalDateTime firstUpdatedAt = jdbc.queryForObject(
                "SELECT updated_at FROM push_subscriptions WHERE endpoint = ?",
                LocalDateTime.class, "https://push.example.test/restart");

        WebPushService restartedService = new WebPushService(properties, subscriptions, customers);
        Thread.sleep(10);
        restartedService.save(new PushSubscriptionRequest(
                "https://push.example.test/restart", "key-v2", "auth-v2"), customerId, sessionId);
        PushSubscriptionEntity persisted = subscriptions.findAllByCustomerId(customerId)
                .stream().findFirst().orElseThrow();

        assertNotNull(persisted.getId());
        assertEquals("key-v2", persisted.getP256dh());
        assertEquals("auth-v2", persisted.getAuth());
        LocalDateTime secondUpdatedAt = jdbc.queryForObject(
                "SELECT updated_at FROM push_subscriptions WHERE endpoint = ?",
                LocalDateTime.class, "https://push.example.test/restart");
        assertTrue(secondUpdatedAt.isAfter(firstUpdatedAt));
        assertEquals(1, subscriptions.findAllByCustomerId(customerId).size());
    }

    @Test
    void concurrentRegistrationForSameCustomerIsIdempotent() throws Exception {
        String endpoint = "https://push.example.test/concurrent-same-customer-" + UUID.randomUUID();
        WebPushService service = enabledService();
        List<Throwable> failures = runConcurrently(
                () -> service.save(new PushSubscriptionRequest(endpoint, "key-a", "auth-a"), customerId, sessionId),
                () -> service.save(new PushSubscriptionRequest(endpoint, "key-b", "auth-b"), customerId, sessionId));

        assertTrue(failures.stream().allMatch(failure -> failure == null), failures.toString());
        assertEquals(1, countSubscriptions(endpoint));
        assertEquals(customerId, jdbc.queryForObject(
                "SELECT customer_id FROM push_subscriptions WHERE endpoint = ?",
                UUID.class, endpoint));
        PushSubscriptionEntity persisted = subscriptions.findByEndpoint(endpoint).orElseThrow();
        assertTrue(Set.of("key-a:auth-a", "key-b:auth-b")
                .contains(persisted.getP256dh() + ":" + persisted.getAuth()));
    }

    @Test
    void concurrentRegistrationForDifferentCustomersRejectsOnlyTheLoser() throws Exception {
        String endpoint = "https://push.example.test/concurrent-different-customers-" + UUID.randomUUID();
        WebPushService service = enabledService();
        List<Throwable> failures = runConcurrently(
                () -> service.save(new PushSubscriptionRequest(endpoint, "key-a", "auth-a"), customerId, sessionId),
                () -> service.save(new PushSubscriptionRequest(endpoint, "key-b", "auth-b"), secondCustomerId, secondCustomerSessionId));

        assertEquals(1, failures.stream().filter(failure -> failure == null).count());
        List<Throwable> errors = failures.stream().filter(failure -> failure != null).toList();
        assertEquals(1, errors.size());
        assertInstanceOf(com.barbersaas.exception.BusinessException.class, errors.get(0));
        assertFalse(errors.get(0) instanceof org.springframework.dao.DataIntegrityViolationException);
        assertEquals(1, countSubscriptions(endpoint));
        UUID owner = jdbc.queryForObject(
                "SELECT customer_id FROM push_subscriptions WHERE endpoint = ?",
                UUID.class, endpoint);
        assertTrue(Set.of(customerId, secondCustomerId).contains(owner));
    }

    @Test
    void anotherBrowserForSameCustomerCannotTakeOverAnEndpoint() {
        String endpoint = "https://push.example.test/same-customer-other-session-" + UUID.randomUUID();
        WebPushService service = enabledService();
        service.save(new PushSubscriptionRequest(endpoint, "key-a", "auth-a"), customerId, sessionId);
        org.junit.jupiter.api.Assertions.assertThrows(com.barbersaas.exception.BusinessException.class,
                () -> service.save(new PushSubscriptionRequest(endpoint, "key-b", "auth-b"), customerId, secondSessionId));
        assertEquals(sessionId, jdbc.queryForObject(
                "SELECT access_session_id FROM push_subscriptions WHERE endpoint = ?", UUID.class, endpoint));
    }

    @Test
    void privatePushLookupReturnsOnlyTheSessionGrantedTheAppointment() {
        WebPushService service = enabledService();
        service.save(new PushSubscriptionRequest("https://push.example.test/session-a", "key-a", "auth-a"), customerId, sessionId);
        service.save(new PushSubscriptionRequest("https://push.example.test/session-b", "key-b", "auth-b"), customerId, secondSessionId);

        List<PushSubscriptionEntity> targets = subscriptions.findAllForAppointment(appointmentId, LocalDateTime.now());

        assertEquals(1, targets.size());
        assertEquals(sessionId, targets.get(0).getAccessSessionId());
        assertEquals("https://push.example.test/session-a", targets.get(0).getEndpoint());
    }

    @Test
    void reminderLookupRequiresExplicitConsentAndAnActiveSession() {
        WebPushService service = enabledService();
        service.save(new PushSubscriptionRequest(
                "https://push.example.test/reminders", "key", "auth"), customerId, sessionId);

        assertTrue(subscriptions.findAllForReminderAppointment(appointmentId, LocalDateTime.now()).isEmpty());

        jdbc.update("UPDATE customer_access_session_appointments SET reminders_enabled = true WHERE session_id = ? AND appointment_id = ?",
                sessionId, appointmentId);
        assertEquals(1, subscriptions.findAllForReminderAppointment(appointmentId, LocalDateTime.now()).size());

        jdbc.update("UPDATE customer_access_sessions SET created_at = ?, last_used_at = ?, expires_at = ? WHERE id = ?",
                LocalDateTime.now().minusDays(2), LocalDateTime.now().minusDays(2),
                LocalDateTime.now().minusMinutes(1), sessionId);
        assertTrue(subscriptions.findAllForReminderAppointment(appointmentId, LocalDateTime.now()).isEmpty());

        jdbc.update("UPDATE customer_access_sessions SET expires_at = ?, revoked_at = ? WHERE id = ?",
                LocalDateTime.now().plusDays(1), LocalDateTime.now(), sessionId);
        assertTrue(subscriptions.findAllForReminderAppointment(appointmentId, LocalDateTime.now()).isEmpty());
    }

    @Test
    void subscriptionWithoutSessionFromBeforeV5CannotReceiveReminder() {
        jdbc.update("UPDATE customer_access_session_appointments SET reminders_enabled = true WHERE session_id = ? AND appointment_id = ?",
                sessionId, appointmentId);
        jdbc.update("INSERT INTO push_subscriptions (id,customer_id,access_session_id,endpoint,p256dh,auth,created_at,updated_at) "
                        + "VALUES (?, ?, NULL, ?, 'legacy-key', 'legacy-auth', ?, ?)",
                UUID.randomUUID(), customerId, "https://push.example.test/legacy-" + UUID.randomUUID(),
                LocalDateTime.now(), LocalDateTime.now());

        List<PushSubscriptionEntity> targets = subscriptions.findAllForReminderAppointment(
                appointmentId, LocalDateTime.now());

        assertTrue(targets.isEmpty());
    }

    @Test
    void subscriptionCanBeReboundOnlyAfterItsPreviousSessionIsRevokedOrExpired() {
        String endpoint = "https://push.example.test/recovered-session-" + UUID.randomUUID();
        WebPushService service = enabledService();
        service.save(new PushSubscriptionRequest(endpoint, "old-key", "old-auth"), customerId, sessionId);
        jdbc.update("UPDATE customer_access_sessions SET revoked_at = ? WHERE id = ?",
                LocalDateTime.now(), sessionId);

        service.save(new PushSubscriptionRequest(endpoint, "new-key", "new-auth"), customerId, secondSessionId);

        PushSubscriptionEntity rebound = subscriptions.findByEndpoint(endpoint).orElseThrow();
        assertEquals(customerId, rebound.getCustomer().getId());
        assertEquals(secondSessionId, rebound.getAccessSessionId());
        assertEquals("new-key", rebound.getP256dh());
        assertEquals("new-auth", rebound.getAuth());
    }

    private WebPushService enabledService() {
        return new WebPushService(enabledProperties(), subscriptions, customers);
    }

    private PushProperties enabledProperties() {
        PushProperties properties = new PushProperties();
        properties.setEnabled(true);
        properties.setVapidPublicKey("public");
        properties.setVapidPrivateKey("private");
        properties.setVapidSubject("mailto:test@example.com");
        return properties;
    }

    private List<Throwable> runConcurrently(ThrowingRunnable... operations)
            throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(operations.length);
        CountDownLatch ready = new CountDownLatch(operations.length);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Throwable>> futures = new ArrayList<>();
            for (ThrowingRunnable operation : operations) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        operation.run();
                        return null;
                    } catch (Throwable failure) {
                        return failure;
                    }
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            List<Throwable> failures = new ArrayList<>();
            for (Future<Throwable> future : futures) {
                failures.add(future.get(10, TimeUnit.SECONDS));
            }
            return failures;
        } finally {
            executor.shutdownNow();
        }
    }

    private int countSubscriptions(String endpoint) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM push_subscriptions WHERE endpoint = ?",
                Integer.class, endpoint);
    }

    private void insertCustomer(UUID id, String name) {
        jdbc.update(
                "INSERT INTO customers (id, name, phone, active, barbershop_id) VALUES (?, ?, ?, ?, ?)",
                id, name, "(11) 90000-" + id.toString().substring(0, 4), true, barbershopId);
    }

    private UUID insertSession(UUID customer) {
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO customer_access_sessions "
                        + "(id,barbershop_id,customer_id,token_hash,created_at,last_used_at,expires_at,absolute_expires_at) "
                        + "VALUES (?,?,?,?,?,?,?,?)",
                id, barbershopId, customer, UUID.randomUUID().toString().replace("-", ""),
                now, now, now.plusDays(90), now.plusDays(365));
        return id;
    }

    private void insertBarberAndAppointments() {
        jdbc.update("INSERT INTO barbers (id,name,email,phone,active,barbershop_id) VALUES (?, ?, ?, ?, true, ?)",
                barberId, "Push Scope Barber", barberId + "@example.test", "11999990000", barbershopId);
        jdbc.update("INSERT INTO appointments "
                        + "(id,customer_id,barber_id,total_price,appointment_date_time,status,created_at,cancel_token,reserved_duration_minutes) "
                        + "VALUES (?, ?, ?, 40, ?, 'SCHEDULED', now(), ?, 30)",
                appointmentId, customerId, barberId, LocalDateTime.now().plusDays(3), "push-scope-" + appointmentId);
        jdbc.update("INSERT INTO appointments "
                        + "(id,customer_id,barber_id,total_price,appointment_date_time,status,created_at,cancel_token,reserved_duration_minutes) "
                        + "VALUES (?, ?, ?, 40, ?, 'SCHEDULED', now(), ?, 30)",
                secondAppointmentId, customerId, barberId, LocalDateTime.now().plusDays(4), "push-scope-" + secondAppointmentId);
    }

    private void insertGrant(UUID session, UUID appointment) {
        jdbc.update("INSERT INTO customer_access_session_appointments "
                        + "(id,session_id,appointment_id,customer_id,barber_id,barbershop_id,granted_at) "
                        + "VALUES (?,?,?,?,?,?,?)",
                UUID.randomUUID(), session, appointment, customerId, barberId, barbershopId, LocalDateTime.now());
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
