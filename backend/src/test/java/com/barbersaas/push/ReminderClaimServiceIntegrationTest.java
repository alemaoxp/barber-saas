package com.barbersaas.push;

import com.barbersaas.push.enums.ReminderDeliveryStatus;
import com.barbersaas.push.enums.ReminderKind;
import com.barbersaas.push.service.ReminderClaimService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = "push.reminders.scheduler-enabled=false")
@ActiveProfiles("local")
class ReminderClaimServiceIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ReminderClaimService claims;

    @Autowired
    private ApplicationContext applicationContext;

    private UUID customerId;
    private UUID appointmentId;
    private LocalDateTime appointmentDateTime;
    private String endpoint;
    private String endpointFingerprint;

    @BeforeEach
    void setUp() {
        UUID[] barber = jdbc.queryForObject(
                "SELECT id, barbershop_id FROM barbers ORDER BY id LIMIT 1",
                (result, row) -> new UUID[]{
                        result.getObject("id", UUID.class),
                        result.getObject("barbershop_id", UUID.class)});
        customerId = UUID.randomUUID();
        appointmentId = UUID.randomUUID();
        appointmentDateTime = LocalDateTime.of(2090, 1, 1, 0, 0)
                .plusMinutes(Math.floorMod(UUID.randomUUID().hashCode(), 365 * 24 * 60));
        endpoint = "https://push.example.test/reminder-" + UUID.randomUUID();
        endpointFingerprint = ReminderClaimService.fingerprint(endpoint);
        jdbc.update("INSERT INTO customers (id, name, phone, active, barbershop_id) VALUES (?, ?, ?, ?, ?)",
                customerId, "Reminder test", "(00) 00000-" + customerId.toString().substring(0, 4),
                true, barber[1]);
        jdbc.update("INSERT INTO appointments "
                        + "(id, customer_id, barber_id, appointment_date_time, status, created_at) "
                        + "VALUES (?, ?, ?, ?, 'SCHEDULED', CURRENT_TIMESTAMP)",
                appointmentId, customerId, barber[0], appointmentDateTime);
    }

    @AfterEach
    void tearDown() {
        if (appointmentId != null) {
            jdbc.update("DELETE FROM appointment_reminder_deliveries WHERE appointment_id = ?", appointmentId);
            jdbc.update("DELETE FROM appointments WHERE id = ?", appointmentId);
        }
        if (customerId != null) {
            jdbc.update("DELETE FROM customers WHERE id = ?", customerId);
        }
    }

    @Test
    void duplicateAndRecreatedServiceCannotReclaimPersistedDelivery() {
        var first = claims.claim(appointmentId, appointmentDateTime, ReminderKind.H24, endpointFingerprint);
        var recreatedService = new ReminderClaimService(jdbc, transactionManager);

        assertTrue(first.isPresent());
        assertTrue(claims.claim(appointmentId, appointmentDateTime, ReminderKind.H24,
                endpointFingerprint).isEmpty());
        assertTrue(recreatedService.claim(appointmentId, appointmentDateTime, ReminderKind.H24,
                endpointFingerprint).isEmpty());
        assertEquals(1, countDeliveries());
        String persistedFingerprint = jdbc.queryForObject(
                "SELECT endpoint_fingerprint FROM appointment_reminder_deliveries WHERE appointment_id = ?",
                String.class, appointmentId).trim();
        assertEquals(endpointFingerprint, persistedFingerprint);
        assertFalse(persistedFingerprint.contains(endpoint));

        claims.complete(first.orElseThrow(), ReminderDeliveryStatus.ACCEPTED, "HTTP 201");
        assertEquals("ACCEPTED", jdbc.queryForObject(
                "SELECT status FROM appointment_reminder_deliveries WHERE id = ?",
                String.class, first.orElseThrow()));
    }

    @Test
    void automatedPushSchedulerIsDisabledDuringTests() {
        assertFalse(applicationContext.containsBean("appointmentReminderScheduler"));
    }

    @Test
    void separateReminderTypesAndDevicesHaveIndependentKeys() {
        assertTrue(claims.claim(appointmentId, appointmentDateTime, ReminderKind.H24,
                endpointFingerprint).isPresent());
        assertTrue(claims.claim(appointmentId, appointmentDateTime, ReminderKind.H2,
                endpointFingerprint).isPresent());
        assertTrue(claims.claim(appointmentId, appointmentDateTime, ReminderKind.H24,
                ReminderClaimService.fingerprint("https://push.example.test/second-device")).isPresent());
        assertEquals(3, countDeliveries());
    }

    @Test
    void canceledOrRescheduledAppointmentCannotBeClaimedForItsOldTime() {
        jdbc.update("UPDATE appointments SET status = 'CANCELED' WHERE id = ?", appointmentId);
        assertTrue(claims.claim(appointmentId, appointmentDateTime, ReminderKind.H24,
                endpointFingerprint).isEmpty());

        jdbc.update("UPDATE appointments SET status = 'SCHEDULED', appointment_date_time = ? WHERE id = ?",
                appointmentDateTime.plusHours(1), appointmentId);
        assertTrue(claims.claim(appointmentId, appointmentDateTime, ReminderKind.H24,
                endpointFingerprint).isEmpty());
        assertTrue(claims.claim(appointmentId, appointmentDateTime.plusHours(1), ReminderKind.H24,
                endpointFingerprint).isPresent());
    }

    @Test
    void concurrentSchedulersClaimTheSameKeyOnlyOnce() throws Exception {
        List<Boolean> results = runConcurrently(
                () -> claims.claim(appointmentId, appointmentDateTime,
                        ReminderKind.H2, endpointFingerprint).isPresent(),
                () -> claims.claim(appointmentId, appointmentDateTime,
                        ReminderKind.H2, endpointFingerprint).isPresent());

        assertEquals(1, results.stream().filter(Boolean::booleanValue).count());
        assertEquals(1, countDeliveries());
    }

    private int countDeliveries() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointment_reminder_deliveries WHERE appointment_id = ?",
                Integer.class, appointmentId);
    }

    private List<Boolean> runConcurrently(ThrowingBoolean... operations) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(operations.length);
        CountDownLatch ready = new CountDownLatch(operations.length);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (ThrowingBoolean operation : operations) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return operation.run();
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            List<Boolean> results = new ArrayList<>();
            for (Future<Boolean> future : futures) {
                results.add(future.get(10, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    @FunctionalInterface
    private interface ThrowingBoolean {
        boolean run() throws Exception;
    }
}
