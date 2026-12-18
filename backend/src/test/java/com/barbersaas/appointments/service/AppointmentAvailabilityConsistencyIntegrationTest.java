package com.barbersaas.appointments.service;

import com.barbersaas.appointments.dto.AppointmentResponse;
import com.barbersaas.appointments.dto.CreateAppointmentRequest;
import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.event.AvailableSlotCreatedEvent;
import com.barbersaas.availableslot.entity.AvailableSlotEntity;
import com.barbersaas.availableslot.enums.AvailableSlotStatus;
import com.barbersaas.availableslot.repository.AvailableSlotRepository;
import com.barbersaas.availabilityinterest.enums.AvailabilityInterestStatus;
import com.barbersaas.availabilityinterest.repository.AvailabilityInterestRepository;
import com.barbersaas.barbers.repository.BarberRepository;
import com.barbersaas.push.service.AvailabilityPushNotifier;
import com.barbersaas.push.service.WebPushService;
import com.barbersaas.scheduleblock.service.ScheduleBlockService;
import com.barbersaas.weeklyschedule.service.WeeklyScheduleService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("prod")
class AppointmentAvailabilityConsistencyIntegrationTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private AppointmentService appointments;
    @Autowired private AvailabilityInterestRepository interestRepository;
    @Autowired private AvailableSlotRepository slotRepository;
    @Autowired private WeeklyScheduleService weeklySchedule;
    @Autowired private BarberRepository barberRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private AvailabilityPushNotifier notifier;
    @MockitoBean private WebPushService webPushService;
    @MockitoSpyBean private AvailabilityPushNotifier notifierSpy;

    private UUID shopId;
    private UUID barberId;
    private UUID scheduleId;
    private UUID serviceId;
    private UUID customerAId;
    private UUID customerBId;
    private UUID otherBarberId;
    private UUID otherScheduleId;
    private LocalDate baseDate;

    @BeforeEach
    void createIsolatedFixture() {
        shopId = UUID.randomUUID();
        barberId = UUID.randomUUID();
        scheduleId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        customerAId = UUID.randomUUID();
        customerBId = UUID.randomUUID();

        jdbc.update("INSERT INTO barbershops(id,name,active) VALUES (?, 'Consistency fixture', true)", shopId);
        jdbc.update("INSERT INTO barbers(id,name,email,phone,active,barbershop_id) VALUES (?, 'Fixture barber', ?, '11980000001', true, ?)",
                barberId, barberId + "@example.test", shopId);
        insertCustomer(customerAId, "11980000002");
        insertCustomer(customerBId, "11980000003");
        jdbc.update("INSERT INTO services(id,name,duration_minutes,price,active,barbershop_id) VALUES (?, 'Fixture cut', 30, 50, true, ?)",
                serviceId, shopId);
        jdbc.update("INSERT INTO barber_schedules(id,barber_id,max_booking_days,default_break_minutes) VALUES (?, ?, 30, 0)",
                scheduleId, barberId);
        for (DayOfWeek day : DayOfWeek.values()) {
            UUID weeklyId = UUID.randomUUID();
            jdbc.update("INSERT INTO weekly_schedule(id,barber_schedule_id,day_of_week,start_time,end_time,working_day,configuration_mode,default_duration_minutes) VALUES (?, ?, ?, '09:00', '18:00', true, 'MANUAL', 30)",
                    weeklyId, scheduleId, day.name());
            for (String time : List.of("10:00", "11:00", "12:00", "13:00")) {
                jdbc.update("INSERT INTO weekly_schedule_slots(weekly_schedule_id,slot_time) VALUES (?, ?)",
                        weeklyId, LocalTime.parse(time));
            }
        }
        baseDate = LocalDate.now(ZoneId.of("America/Sao_Paulo")).plusDays(5);
    }

    @AfterEach
    void removeOnlyFixtureRows() {
        if (barberId == null) return;
        if (otherBarberId != null) {
            jdbc.update("DELETE FROM availability_interests WHERE appointment_id IN (SELECT id FROM appointments WHERE barber_id = ?)", otherBarberId);
            jdbc.update("DELETE FROM appointment_reminder_deliveries WHERE appointment_id IN (SELECT id FROM appointments WHERE barber_id = ?)", otherBarberId);
            jdbc.update("DELETE FROM appointment_services WHERE appointment_id IN (SELECT id FROM appointments WHERE barber_id = ?)", otherBarberId);
            jdbc.update("DELETE FROM appointments WHERE barber_id = ?", otherBarberId);
            jdbc.update("DELETE FROM available_slots WHERE barber_id = ?", otherBarberId);
            jdbc.update("DELETE FROM weekly_schedule_slots WHERE weekly_schedule_id IN (SELECT id FROM weekly_schedule WHERE barber_schedule_id = ?)", otherScheduleId);
            jdbc.update("DELETE FROM weekly_schedule WHERE barber_schedule_id = ?", otherScheduleId);
            jdbc.update("DELETE FROM barber_schedules WHERE id = ?", otherScheduleId);
            jdbc.update("DELETE FROM barbers WHERE id = ?", otherBarberId);
        }
        jdbc.update("DELETE FROM availability_interests WHERE appointment_id IN (SELECT id FROM appointments WHERE barber_id = ?)", barberId);
        jdbc.update("DELETE FROM appointment_reminder_deliveries WHERE appointment_id IN (SELECT id FROM appointments WHERE barber_id = ?)", barberId);
        jdbc.update("DELETE FROM appointment_services WHERE appointment_id IN (SELECT id FROM appointments WHERE barber_id = ?)", barberId);
        jdbc.update("DELETE FROM appointments WHERE barber_id = ?", barberId);
        jdbc.update("DELETE FROM available_slots WHERE barber_id = ?", barberId);
        jdbc.update("DELETE FROM schedule_blocks WHERE barber_schedule_id = ?", scheduleId);
        jdbc.update("DELETE FROM weekly_schedule_slots WHERE weekly_schedule_id IN (SELECT id FROM weekly_schedule WHERE barber_schedule_id = ?)", scheduleId);
        jdbc.update("DELETE FROM weekly_schedule WHERE barber_schedule_id = ?", scheduleId);
        jdbc.update("DELETE FROM barber_schedules WHERE id = ?", scheduleId);
        jdbc.update("DELETE FROM customers WHERE id IN (?, ?)", customerAId, customerBId);
        jdbc.update("DELETE FROM services WHERE id = ?", serviceId);
        jdbc.update("DELETE FROM barbers WHERE id = ?", barberId);
        jdbc.update("DELETE FROM barbershops WHERE id = ?", shopId);
    }

    @Test
    void cancelCancelsOnlyTheAppointmentsActiveInterestAndKeepsOtherInterests() {
        AppointmentResponse canceledAppointment = createAppointment(customerAId, at(10, 0));
        AppointmentResponse otherAppointment = createAppointment(customerBId, baseDate.plusDays(1).atTime(12, 0));
        UUID canceledInterest = createInterest(customerAId, canceledAppointment.getId());
        UUID otherInterest = createInterest(customerBId, otherAppointment.getId());

        appointments.delete(barberId, canceledAppointment.getId());

        assertEquals(AvailabilityInterestStatus.CANCELED,
                interestRepository.findById(canceledInterest).orElseThrow().getStatus());
        assertEquals(AvailabilityInterestStatus.ACTIVE,
                interestRepository.findById(otherInterest).orElseThrow().getStatus());
        assertTrue(slotRepository.findByBarberIdAndAvailableDateTime(barberId, at(10, 0)).isPresent());
        verify(webPushService).sendAvailabilityNotification(
                otherAppointment.getId(), otherInterest,
                slotRepository.findByBarberIdAndAvailableDateTime(barberId, at(10, 0)).orElseThrow().getId());
        verify(webPushService, never()).sendAvailabilityNotification(
                org.mockito.ArgumentMatchers.eq(canceledAppointment.getId()),
                org.mockito.ArgumentMatchers.eq(canceledInterest), any());
    }

    @Test
    void cancelWithoutAnActiveInterestStillReleasesAnActuallyFreeSlot() {
        AppointmentResponse appointment = createAppointment(customerAId, at(10, 0));

        appointments.cancelPublicById(barberId, appointment.getId());

        assertEquals(AppointmentStatus.CANCELED, appointmentStatus(appointment.getId()));
        assertEquals(AvailableSlotStatus.AVAILABLE, slotRepository
                .findByBarberIdAndAvailableDateTime(barberId, at(10, 0)).orElseThrow().getStatus());
    }

    @Test
    void newReservationMarksPreviouslyAvailableSlotBooked() {
        AppointmentResponse original = createAppointment(customerAId, at(10, 0));
        appointments.delete(barberId, original.getId());
        var slot = slotRepository.findByBarberIdAndAvailableDateTime(barberId, at(10, 0)).orElseThrow();
        assertEquals(AvailableSlotStatus.AVAILABLE, slot.getStatus());

        AppointmentResponse replacement = createAppointment(customerBId, at(10, 0));

        assertEquals(AppointmentStatus.SCHEDULED, appointmentStatus(replacement.getId()));
        assertEquals(AvailableSlotStatus.BOOKED,
                slotRepository.findById(slot.getId()).orElseThrow().getStatus());
        assertEquals(1, scheduledCount(at(10, 0)));
    }

    @Test
    void cancelRefreshesAvailabilityGenerationForAnOldAvailableRow() {
        AvailableSlotEntity slot = saveAvailableSlot(at(10, 0));
        AppointmentResponse occupyingAppointment = createAppointment(customerAId, at(10, 0));
        AppointmentResponse interestedAppointment = createAppointment(customerBId, at(12, 0));
        UUID interestId = createInterest(customerBId, interestedAppointment.getId());
        LocalDateTime staleGeneration = LocalDateTime.now(ZoneId.of("America/Sao_Paulo")).minusMinutes(1);
        jdbc.update("UPDATE available_slots SET status = 'AVAILABLE', created_at = ? WHERE id = ?",
                staleGeneration, slot.getId());

        appointments.delete(barberId, occupyingAppointment.getId());

        var refreshed = slotRepository.findById(slot.getId()).orElseThrow();
        var interest = interestRepository.findById(interestId).orElseThrow();
        assertEquals(AvailableSlotStatus.AVAILABLE, refreshed.getStatus());
        assertTrue(refreshed.getCreatedAt().isAfter(interest.getCreatedAt()));
        verify(webPushService).sendAvailabilityNotification(interestedAppointment.getId(), interestId, slot.getId());
    }

    @Test
    void cancelDoesNotRegisterOrPublishWhenABlockStillMakesTheTimeUnavailable() {
        AppointmentResponse appointment = createAppointment(customerAId, at(10, 0));
        createInterest(customerBId, createAppointment(customerBId, baseDate.plusDays(1).atTime(12, 0)).getId());
        jdbc.update("INSERT INTO schedule_blocks(id,barber_schedule_id,start_date_time,end_date_time,reason,created_at,origin) VALUES (?, ?, ?, ?, 'fixture block', CURRENT_TIMESTAMP, 'GENERAL')",
                UUID.randomUUID(), scheduleId, at(10, 0).minusMinutes(10), at(10, 0).plusMinutes(10));

        appointments.delete(barberId, appointment.getId());

        assertTrue(slotRepository.findByBarberIdAndAvailableDateTime(barberId, at(10, 0)).isEmpty());
        verify(notifierSpy, never()).notifyEligibleCustomers(any(AvailableSlotCreatedEvent.class));
        verify(webPushService, never()).sendAvailabilityNotification(any(), any(), any());
    }

    @Test
    void notifierSkipsAnOccupiedSlotEvenWhenAnOldRowStillSaysAvailable() {
        createAppointment(customerAId, at(10, 0));
        AppointmentResponse interested = createAppointment(customerBId, at(12, 0));
        UUID interest = createInterest(customerBId, interested.getId());
        AvailableSlotEntity staleSlot = saveAvailableSlot(at(10, 0));

        notifier.notifyEligibleCustomers(new AvailableSlotCreatedEvent(barberId, at(10, 0), staleSlot.getId()));

        verify(webPushService, never()).sendAvailabilityNotification(
                interested.getId(), interest, staleSlot.getId());
    }

    @Test
    void repeatedAvailabilityPublicationCreatesOnlyOnePushTransition() {
        AppointmentResponse interested = createAppointment(customerAId, at(12, 0));
        UUID interest = createInterest(customerAId, interested.getId());

        appointments.publishAvailableSlotIfFree(barberId, at(10, 0));
        appointments.publishAvailableSlotIfFree(barberId, at(10, 0));

        var slot = slotRepository.findByBarberIdAndAvailableDateTime(barberId, at(10, 0)).orElseThrow();
        verify(webPushService, times(1)).sendAvailabilityNotification(interested.getId(), interest, slot.getId());
    }

    @Test
    void notifierSkipsBlockedSlots() {
        AppointmentResponse interested = createAppointment(customerBId, at(12, 0));
        UUID interest = createInterest(customerBId, interested.getId());
        AvailableSlotEntity slot = saveAvailableSlot(at(10, 0));
        jdbc.update("INSERT INTO schedule_blocks(id,barber_schedule_id,start_date_time,end_date_time,reason,created_at,origin) VALUES (?, ?, ?, ?, 'fixture block', CURRENT_TIMESTAMP, 'GENERAL')",
                UUID.randomUUID(), scheduleId, at(10, 0).minusMinutes(10), at(10, 0).plusMinutes(10));

        notifier.notifyEligibleCustomers(new AvailableSlotCreatedEvent(barberId, at(10, 0), slot.getId()));

        verify(webPushService, never()).sendAvailabilityNotification(interested.getId(), interest, slot.getId());
    }

    @Test
    void notifierSkipsPastSlots() {
        AppointmentResponse interested = createAppointment(customerAId, at(12, 0));
        UUID interest = createInterest(customerAId, interested.getId());
        LocalDateTime past = LocalDateTime.now(ZoneId.of("America/Sao_Paulo")).minusDays(1).withHour(10).withMinute(0).withSecond(0).withNano(0);
        AvailableSlotEntity slot = saveAvailableSlot(past);

        notifier.notifyEligibleCustomers(new AvailableSlotCreatedEvent(barberId, past, slot.getId()));

        verify(webPushService, never()).sendAvailabilityNotification(interested.getId(), interest, slot.getId());
    }

    @Test
    void sameBarberReservationCompletesAfterPushAttemptTimesOut() throws Exception {
        AppointmentResponse interested = createAppointment(customerBId, at(12, 0));
        UUID interest = createInterest(customerBId, interested.getId());
        AvailableSlotEntity slot = saveAvailableSlot(at(10, 0));
        CountDownLatch pushStarted = new CountDownLatch(1);
        CountDownLatch timeoutElapsed = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            pushStarted.countDown();
            assertTrue(timeoutElapsed.await(3, TimeUnit.SECONDS));
            return null; // The real WebPushService records the timeout and continues its loop.
        }).when(webPushService).sendAvailabilityNotification(interested.getId(), interest, slot.getId());

        ExecutorService notifierExecutor = Executors.newSingleThreadExecutor();
        ScheduledExecutorService timeoutExecutor = Executors.newSingleThreadScheduledExecutor();
        try {
            Future<?> notification = notifierExecutor.submit(() -> notifier.notifyEligibleCustomers(
                    new AvailableSlotCreatedEvent(barberId, at(10, 0), slot.getId())));
            assertTrue(pushStarted.await(5, TimeUnit.SECONDS));
            timeoutExecutor.schedule(timeoutElapsed::countDown, 250, TimeUnit.MILLISECONDS);

            long startedAt = System.nanoTime();
            AppointmentResponse replacement = createAppointment(customerAId, at(10, 0));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

            notification.get(5, TimeUnit.SECONDS);
            assertTrue(elapsedMillis >= 150, "same-barber reservation must wait while the bounded attempt runs");
            assertTrue(elapsedMillis < 2_000, "same-barber reservation must proceed after the attempt timeout");
            assertEquals(AppointmentStatus.SCHEDULED, appointmentStatus(replacement.getId()));
            assertEquals(AvailableSlotStatus.BOOKED,
                    slotRepository.findById(slot.getId()).orElseThrow().getStatus());
            assertEquals(1, scheduledCount(at(10, 0)));
        } finally {
            timeoutElapsed.countDown();
            timeoutExecutor.shutdownNow();
            notifierExecutor.shutdownNow();
        }
    }

    @Test
    void anotherBarberReservationDoesNotWaitForPushAttempt() throws Exception {
        otherBarberId = createOtherBarberAndSchedule();
        AppointmentResponse interested = createAppointment(customerBId, at(12, 0));
        UUID interest = createInterest(customerBId, interested.getId());
        AvailableSlotEntity slot = saveAvailableSlot(at(10, 0));
        CountDownLatch pushStarted = new CountDownLatch(1);
        CountDownLatch allowPushAttemptToFinish = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            pushStarted.countDown();
            assertTrue(allowPushAttemptToFinish.await(5, TimeUnit.SECONDS));
            return null;
        }).when(webPushService).sendAvailabilityNotification(interested.getId(), interest, slot.getId());

        ExecutorService notifierExecutor = Executors.newSingleThreadExecutor();
        try {
            Future<?> notification = notifierExecutor.submit(() -> notifier.notifyEligibleCustomers(
                    new AvailableSlotCreatedEvent(barberId, at(10, 0), slot.getId())));
            assertTrue(pushStarted.await(5, TimeUnit.SECONDS));

            long startedAt = System.nanoTime();
            AppointmentResponse otherBarberAppointment = appointments.create(otherBarberId,
                    new CreateAppointmentRequest(customerAId, List.of(serviceId), at(10, 0), null));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

            assertTrue(elapsedMillis < 1_000,
                    "a Push attempt holding one barber schedule must not hold another barber schedule");
            assertEquals(AppointmentStatus.SCHEDULED, appointmentStatus(otherBarberAppointment.getId()));
            allowPushAttemptToFinish.countDown();
            notification.get(5, TimeUnit.SECONDS);
        } finally {
            allowPushAttemptToFinish.countDown();
            notifierExecutor.shutdownNow();
        }
    }

    @Test
    void rollbackRestoresAppointmentAndInterestAndDoesNotPublishPush() {
        AppointmentResponse appointment = createAppointment(customerAId, at(10, 0));
        UUID interest = createInterest(customerAId, appointment.getId());

        new TransactionTemplate(transactionManager).execute(status -> {
            appointments.delete(barberId, appointment.getId());
            status.setRollbackOnly();
            return null;
        });

        assertEquals(AppointmentStatus.SCHEDULED, appointmentStatus(appointment.getId()));
        assertEquals(AvailabilityInterestStatus.ACTIVE,
                interestRepository.findById(interest).orElseThrow().getStatus());
        assertTrue(slotRepository.findByBarberIdAndAvailableDateTime(barberId, at(10, 0)).isEmpty());
        verify(notifierSpy, never()).notifyEligibleCustomers(any(AvailableSlotCreatedEvent.class));
        verify(webPushService, never()).sendAvailabilityNotification(any(), any(), any());
    }

    @Test
    void concurrentCancellationAndNewReservationNeverLeaveAnOccupiedSlotAvailable() throws Exception {
        AppointmentResponse original = createAppointment(customerAId, at(10, 0));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> cancellation = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    appointments.delete(barberId, original.getId());
                    return true;
                } catch (RuntimeException exception) {
                    return false;
                }
            });
            Future<Boolean> reservation = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    createAppointment(customerBId, at(10, 0));
                    return true;
                } catch (RuntimeException exception) {
                    return false;
                }
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertTrue(cancellation.get(15, TimeUnit.SECONDS));
            reservation.get(15, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        long scheduled = scheduledCount(at(10, 0));
        assertTrue(scheduled <= 1);
        var slot = slotRepository.findByBarberIdAndAvailableDateTime(barberId, at(10, 0)).orElseThrow();
        if (scheduled == 1) assertEquals(AvailableSlotStatus.BOOKED, slot.getStatus());
        else assertEquals(AvailableSlotStatus.AVAILABLE, slot.getStatus());
    }

    private void insertCustomer(UUID id, String phone) {
        jdbc.update("INSERT INTO customers(id,name,phone,active,barbershop_id) VALUES (?, 'Fixture customer', ?, true, ?)",
                id, phone, shopId);
    }

    private UUID createOtherBarberAndSchedule() {
        UUID secondBarberId = UUID.randomUUID();
        otherScheduleId = UUID.randomUUID();
        jdbc.update("INSERT INTO barbers(id,name,email,phone,active,barbershop_id) VALUES (?, 'Other fixture barber', ?, '11980000004', true, ?)",
                secondBarberId, secondBarberId + "@example.test", shopId);
        jdbc.update("INSERT INTO barber_schedules(id,barber_id,max_booking_days,default_break_minutes) VALUES (?, ?, 30, 0)",
                otherScheduleId, secondBarberId);
        for (DayOfWeek day : DayOfWeek.values()) {
            UUID weeklyId = UUID.randomUUID();
            jdbc.update("INSERT INTO weekly_schedule(id,barber_schedule_id,day_of_week,start_time,end_time,working_day,configuration_mode,default_duration_minutes) VALUES (?, ?, ?, '09:00', '18:00', true, 'MANUAL', 30)",
                    weeklyId, otherScheduleId, day.name());
            for (String time : List.of("10:00", "11:00", "12:00", "13:00")) {
                jdbc.update("INSERT INTO weekly_schedule_slots(weekly_schedule_id,slot_time) VALUES (?, ?)",
                        weeklyId, LocalTime.parse(time));
            }
        }
        return secondBarberId;
    }

    private AppointmentResponse createAppointment(UUID customerId, LocalDateTime dateTime) {
        return appointments.create(barberId, new CreateAppointmentRequest(customerId, List.of(serviceId), dateTime, null));
    }

    private UUID createInterest(UUID customerId, UUID appointmentId) {
        UUID interestId = UUID.randomUUID();
        jdbc.update("INSERT INTO availability_interests(id,customer_id,appointment_id,created_at,status) VALUES (?, ?, ?, CURRENT_TIMESTAMP, 'ACTIVE')",
                interestId, customerId, appointmentId);
        return interestId;
    }

    private LocalDateTime at(int hour, int minute) {
        return baseDate.atTime(hour, minute);
    }

    private AppointmentStatus appointmentStatus(UUID appointmentId) {
        return jdbc.queryForObject("SELECT status FROM appointments WHERE id = ?", AppointmentStatus.class, appointmentId);
    }

    private AvailableSlotEntity saveAvailableSlot(LocalDateTime dateTime) {
        return slotRepository.saveAndFlush(new AvailableSlotEntity(barberRepository.findById(barberId).orElseThrow(), dateTime));
    }

    private long scheduledCount(LocalDateTime dateTime) {
        return jdbc.queryForObject("SELECT count(*) FROM appointments WHERE barber_id = ? AND appointment_date_time = ? AND status = 'SCHEDULED'",
                Long.class, barberId, dateTime);
    }
}
