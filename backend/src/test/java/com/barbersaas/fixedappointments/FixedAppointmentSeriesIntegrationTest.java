package com.barbersaas.fixedappointments;

import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentOccurrenceResolution;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesEditRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesConfirmRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentActionRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentOverrideRequest;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.exception.NotFoundException;
import com.barbersaas.availabilityinterest.dto.CreateAvailabilityInterestRequest;
import com.barbersaas.availabilityinterest.service.AvailabilityInterestService;
import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.fixedappointments.model.FixedAppointmentExceptionType;
import com.barbersaas.fixedappointments.model.FixedAppointmentWeekdayOrdinal;
import com.barbersaas.appointments.dto.CreateAppointmentRequest;
import com.barbersaas.appointments.event.AvailableSlotCreatedEvent;
import com.barbersaas.fixedappointments.repository.FixedAppointmentOccurrenceExceptionRepository;
import com.barbersaas.fixedappointments.repository.FixedAppointmentActiveWindowRepository;
import com.barbersaas.fixedappointments.repository.FixedAppointmentSeriesRepository;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.fixedappointments.service.FixedAppointmentSeriesService;
import com.barbersaas.fixedappointments.service.FixedAppointmentReservationService;
import com.barbersaas.appointments.service.AppointmentService;
import com.barbersaas.availableslot.entity.AvailableSlotEntity;
import com.barbersaas.availableslot.repository.AvailableSlotRepository;
import com.barbersaas.push.service.AvailabilityPushNotifier;
import com.barbersaas.weeklyschedule.service.WeeklyScheduleService;
import com.barbersaas.weeklyschedule.dto.WeeklyScheduleRequest;
import com.barbersaas.scheduleblock.dto.CreateScheduleBlockRequest;
import com.barbersaas.scheduleblock.service.ScheduleBlockService;
import com.barbersaas.scheduleextras.dto.ScheduleExtraSlotRequest;
import com.barbersaas.scheduleextras.service.ScheduleExtraSlotService;
import com.barbersaas.weeklyschedule.dto.WeeklyScheduleDayDto;
import com.barbersaas.appointments.dto.DailyAgendaSlotStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("prod")
@Transactional
class FixedAppointmentSeriesIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private FixedAppointmentSeriesService series;
    @Autowired private AppointmentRepository appointments;
    @Autowired private AppointmentService appointmentService;
    @Autowired private AvailabilityInterestService availabilityInterests;
    @Autowired private WeeklyScheduleService weeklyScheduleService;
    @Autowired private ScheduleBlockService scheduleBlockService;
    @Autowired private ScheduleExtraSlotService scheduleExtraSlotService;
    @MockitoSpyBean private FixedAppointmentReservationService reservations;
    @MockitoSpyBean private FixedAppointmentOccurrenceExceptionRepository exceptions;
    @MockitoSpyBean private FixedAppointmentActiveWindowRepository activeWindows;
    @MockitoSpyBean private FixedAppointmentSeriesRepository seriesRepository;
    @Autowired private AvailableSlotRepository availableSlots;
    @MockitoSpyBean private AvailabilityPushNotifier availabilityPushNotifier;

    private UUID shopId;
    private UUID barberId;
    private UUID serviceId;
    private UUID customerId;
    private LocalDate startDate;

    @BeforeEach
    void prepareIsolatedFixture() {
        shopId = UUID.randomUUID();
        barberId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        UUID scheduleId = UUID.randomUUID();
        jdbc.update("INSERT INTO barbershops(id,name,active) VALUES (?, 'Fixed fixture', true)", shopId);
        jdbc.update("INSERT INTO barbers(id,name,email,phone,active,barbershop_id) VALUES (?, 'Fixture barber', ?, '11987654321', true, ?)",
                barberId, barberId + "@example.test", shopId);
        jdbc.update("INSERT INTO customers(id,name,phone,active,barbershop_id) VALUES (?, 'Fixture customer', '11987654322', true, ?)",
                customerId, shopId);
        jdbc.update("INSERT INTO services(id,name,duration_minutes,price,active,barbershop_id) VALUES (?, 'Fixture cut', 45, 50, true, ?)",
                serviceId, shopId);
        jdbc.update("INSERT INTO barber_schedules(id,barber_id,max_booking_days,default_break_minutes) VALUES (?, ?, 30, 5)",
                scheduleId, barberId);
        for (DayOfWeek day : DayOfWeek.values()) {
            UUID weeklyId = UUID.randomUUID();
            jdbc.update("INSERT INTO weekly_schedule(id,barber_schedule_id,day_of_week,start_time,end_time,working_day,configuration_mode,default_duration_minutes) VALUES (?, ?, ?, '09:00', '18:00', true, 'MANUAL', 30)",
                    weeklyId, scheduleId, day.name());
            jdbc.update("INSERT INTO weekly_schedule_slots(weekly_schedule_id,slot_time) VALUES (?, '11:00')", weeklyId);
        }
        startDate = LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo")).plusDays(1);
        while (startDate.getDayOfWeek() != DayOfWeek.MONDAY) startDate = startDate.plusDays(1);
    }

    @Test
    void createMaterializesNormalAppointmentsAndSkippingOneOccurrenceReleasesOnlyThatDate() {
        LocalDate end = startDate.plusWeeks(3);
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "(11) 98765-4322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), startDate, end, List.of()));

        assertEquals("ACTIVE", created.status().name());
        List<com.barbersaas.appointments.entity.AppointmentEntity> materialized =
                appointments.findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                        created.id(), startDate.atStartOfDay());
        assertEquals(4, materialized.size());
        assertTrue(materialized.stream().allMatch(item -> item.getStatus() == AppointmentStatus.SCHEDULED));
        assertTrue(materialized.stream().allMatch(item -> item.getReservedDurationMinutes() == 30));
        assertTrue(materialized.stream().allMatch(item -> item.getTotalPrice().intValue() == 50));
        assertFalse(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(11, 0)));

        series.skipOccurrence(shopId, created.id(), startDate);
        var canceled = appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                created.id(), startDate).orElseThrow();
        assertEquals(AppointmentStatus.CANCELED, canceled.getStatus());
        var exception = exceptions.findBySeriesIdAndOriginalOccurrenceDate(created.id(), startDate).orElseThrow();
        assertEquals(FixedAppointmentExceptionType.SKIPPED, exception.getExceptionType());
        assertTrue(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(11, 0)));
        assertEquals(3, appointments.findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                created.id(), startDate.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).count());
        assertNotNull(created.id());
    }

    @Test
    void createDoesNotRepeatFixedSeriesConflictScanForEveryMaterializedOccurrence() {
        var created = createWeeklySeries(startDate, startDate.plusWeeks(3));

        assertEquals(4, appointments.findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                created.id(), startDate.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).count());
        verify(reservations, never()).hasConflict(
                org.mockito.ArgumentMatchers.any(UUID.class),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void overlappingExistingSeriesIsStillRejectedBeforeMaterialization() {
        var existing = createWeeklySeries(startDate, startDate.plusWeeks(3));

        BusinessException conflict = assertThrows(BusinessException.class,
                () -> createWeeklySeries(startDate.plusWeeks(1), startDate.plusWeeks(4)));

        assertTrue(conflict.getMessage().contains("conflit"));
        assertEquals(4, scheduledCount(existing.id()));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM appointments WHERE barber_id = ? "
                + "AND appointment_date_time = ? AND status = 'SCHEDULED'", Integer.class,
                barberId, startDate.atTime(11, 0)));
    }

    @Test
    void recurringValidationAndReservationLookupBatchExceptionsAndWindowsForMultipleSeries() {
        LocalDate distantStart = startDate.plusDays(90);
        while (distantStart.getDayOfWeek() != DayOfWeek.MONDAY) distantStart = distantStart.plusDays(1);
        LocalDate queryStart = distantStart;
        LocalDate distantEnd = distantStart.plusWeeks(3);
        LocalTime[] times = {
                LocalTime.of(11, 0), LocalTime.of(11, 30), LocalTime.of(12, 0),
                LocalTime.of(12, 30), LocalTime.of(13, 0)
        };
        List<UUID> existingSeriesIds = new java.util.ArrayList<>();
        for (LocalTime time : times) {
            if (!time.equals(LocalTime.of(11, 0))) addManualSlot(DayOfWeek.MONDAY, time);
            existingSeriesIds.add(createWeeklySeriesAt(distantStart, distantEnd, time).id());
        }

        // Mix the data shapes that the conflict scan must preserve: a skip, resumed active
        // windows, and a replacement moved to another weekday.
        series.skipOccurrence(shopId, existingSeriesIds.get(0), distantStart);
        series.pause(shopId, existingSeriesIds.get(1), new FixedAppointmentActionRequest(distantStart.plusWeeks(1)));
        series.resume(shopId, existingSeriesIds.get(1), new FixedAppointmentActionRequest(distantStart.plusWeeks(2)));
        addManualSlot(DayOfWeek.TUESDAY, LocalTime.of(14, 0));
        series.overrideOccurrence(shopId, existingSeriesIds.get(2), distantStart,
                new FixedAppointmentOverrideRequest(distantStart.plusDays(1).atTime(14, 0)));

        org.mockito.Mockito.clearInvocations(seriesRepository, activeWindows, exceptions);
        addManualSlot(DayOfWeek.MONDAY, LocalTime.of(13, 30));
        var created = createWeeklySeriesAt(distantStart, distantEnd, LocalTime.of(13, 30));

        assertEquals(0, scheduledCount(created.id()));
        verify(seriesRepository, times(1)).findPotentialConflictCandidates(
                org.mockito.ArgumentMatchers.eq(barberId),
                org.mockito.ArgumentMatchers.eq(com.barbersaas.fixedappointments.model.FixedAppointmentSeriesStatus.ACTIVE),
                org.mockito.ArgumentMatchers.any(LocalDate.class),
                org.mockito.ArgumentMatchers.any(LocalDate.class),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.eq(FixedAppointmentExceptionType.OVERRIDE));
        verify(activeWindows, times(1)).findBySeriesIdInOrderBySeriesIdAscStartsOnAsc(
                org.mockito.ArgumentMatchers.argThat(ids -> ids.size() == existingSeriesIds.size()
                        && ids.containsAll(existingSeriesIds)));
        verify(exceptions, times(1)).findBySeriesIdInOrderBySeriesIdAscOriginalOccurrenceDateAsc(
                org.mockito.ArgumentMatchers.argThat(ids -> ids.size() == existingSeriesIds.size()
                        && ids.containsAll(existingSeriesIds)));
        for (UUID existingId : existingSeriesIds) {
            verify(activeWindows, never()).findBySeriesIdOrderByStartsOn(existingId);
            verify(exceptions, never()).findBySeriesId(existingId);
        }

        org.mockito.Mockito.clearInvocations(seriesRepository, activeWindows, exceptions);
        var logicalReservations = reservations.reservations(barberId, distantStart, distantEnd, null);
        assertFalse(logicalReservations.stream().anyMatch(item ->
                item.seriesId().equals(existingSeriesIds.get(0))
                        && item.originalOccurrenceDate().equals(queryStart)));
        assertFalse(logicalReservations.stream().anyMatch(item ->
                item.seriesId().equals(existingSeriesIds.get(1))
                        && item.originalOccurrenceDate().equals(queryStart.plusWeeks(1))));
        assertTrue(logicalReservations.stream().anyMatch(item ->
                item.seriesId().equals(existingSeriesIds.get(2))
                        && item.originalOccurrenceDate().equals(queryStart)
                        && item.start().equals(queryStart.plusDays(1).atTime(14, 0))));
        verify(seriesRepository, times(1)).findPotentialConflictCandidates(
                org.mockito.ArgumentMatchers.eq(barberId),
                org.mockito.ArgumentMatchers.eq(com.barbersaas.fixedappointments.model.FixedAppointmentSeriesStatus.ACTIVE),
                org.mockito.ArgumentMatchers.any(LocalDate.class),
                org.mockito.ArgumentMatchers.any(LocalDate.class),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.eq(FixedAppointmentExceptionType.OVERRIDE));
        verify(activeWindows, times(1)).findBySeriesIdInOrderBySeriesIdAscStartsOnAsc(
                org.mockito.ArgumentMatchers.argThat(ids -> ids.size() == existingSeriesIds.size() + 1));
        verify(exceptions, times(1)).findBySeriesIdInOrderBySeriesIdAscOriginalOccurrenceDateAsc(
                org.mockito.ArgumentMatchers.argThat(ids -> ids.size() == existingSeriesIds.size() + 1));
        for (UUID existingId : existingSeriesIds) {
            verify(activeWindows, never()).findBySeriesIdOrderByStartsOn(existingId);
            verify(exceptions, never()).findBySeriesId(existingId);
        }
    }

    @Test
    void distantMonthlyOverrideRemainsVisibleToRecurringConflictValidation() {
        LocalDate target = startDate.plusYears(250);
        while (target.getDayOfWeek() != DayOfWeek.MONDAY || target.getDayOfMonth() != 15) {
            target = target.plusDays(1);
        }
        LocalDate conflictDate = target;
        addManualSlot(DayOfWeek.MONDAY, LocalTime.of(12, 0));
        var existing = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.MONTHLY, null, 15,
                LocalTime.of(11, 0), conflictDate, conflictDate.plusMonths(2), List.of()));
        jdbc.update("INSERT INTO fixed_appointment_occurrence_exceptions "
                        + "(id, series_id, original_occurrence_date, exception_type, replacement_date_time, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'OVERRIDE', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                UUID.randomUUID(), existing.id(), conflictDate, conflictDate.atTime(12, 0));

        BusinessException conflict = assertThrows(BusinessException.class, () -> series.create(shopId,
                new FixedAppointmentSeriesRequest(barberId, "Fixture customer", "11987654322", List.of(serviceId),
                        FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                        LocalTime.of(12, 0), startDate, conflictDate, List.of())));

        assertTrue(conflict.getMessage().contains(conflictDate.toString()));
        assertTrue(conflict.getMessage().contains("outra série"));
    }

    @Test
    void distantMonthlyWeekdayRuleStillConflictsAfterBatchCandidateSelection() {
        LocalDate firstMonthlyFriday = secondFridayOnOrAfter(startDate.plusYears(200));
        LocalDate firstWeeklyFriday = startDate.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
        var existing = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.MONTHLY_WEEKDAY, DayOfWeek.FRIDAY, null,
                FixedAppointmentWeekdayOrdinal.SECOND, LocalTime.of(11, 0),
                firstMonthlyFriday, firstMonthlyFriday, List.of()));

        BusinessException conflict = assertThrows(BusinessException.class, () -> series.create(shopId,
                new FixedAppointmentSeriesRequest(barberId, "Fixture customer", "11987654322", List.of(serviceId),
                        FixedAppointmentRecurrence.WEEKLY, DayOfWeek.FRIDAY, null,
                        LocalTime.of(11, 0), firstWeeklyFriday, firstMonthlyFriday, List.of())));

        assertNotNull(existing.id());
        assertTrue(conflict.getMessage().contains(firstMonthlyFriday.toString()));
        assertTrue(conflict.getMessage().contains("outra série"));
    }

    @Test
    void replacementFromOutsideTheComparedRuleRangeRemainsVisible() {
        LocalDate targetMonday = startDate.plusYears(250);
        while (targetMonday.getDayOfWeek() != DayOfWeek.MONDAY) targetMonday = targetMonday.plusDays(1);
        LocalDate originalRuleDate = startDate.plusYears(401);
        while (originalRuleDate.getDayOfWeek() != DayOfWeek.MONDAY) originalRuleDate = originalRuleDate.plusDays(1);
        LocalDate replacementTarget = targetMonday;
        LocalDate originalDate = originalRuleDate;
        addManualSlot(DayOfWeek.MONDAY, LocalTime.of(12, 0));
        var existing = createWeeklySeriesAt(originalDate, originalDate, LocalTime.of(11, 0));
        jdbc.update("INSERT INTO fixed_appointment_occurrence_exceptions "
                        + "(id, series_id, original_occurrence_date, exception_type, replacement_date_time, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'OVERRIDE', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                UUID.randomUUID(), existing.id(), originalDate, replacementTarget.atTime(12, 0));

        BusinessException conflict = assertThrows(BusinessException.class, () -> series.create(shopId,
                new FixedAppointmentSeriesRequest(barberId, "Fixture customer", "11987654322", List.of(serviceId),
                        FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                        LocalTime.of(12, 0), startDate, replacementTarget, List.of())));

        assertTrue(conflict.getMessage().contains(replacementTarget.toString()));
        assertTrue(conflict.getMessage().contains("outra série"));
    }

    @Test
    void seriesPausedAcrossTheProposedDateIsExcludedFromConflictDataBatch() {
        LocalDate distantStart = startDate.plusDays(90);
        while (distantStart.getDayOfWeek() != DayOfWeek.MONDAY) distantStart = distantStart.plusDays(1);
        LocalDate firstPausedDate = distantStart.plusWeeks(2);
        LocalDate resumeDate = distantStart.plusWeeks(6);
        LocalDate gapDate = distantStart.plusWeeks(4);
        var existing = createWeeklySeriesAt(distantStart, distantStart.plusWeeks(8), LocalTime.of(11, 0));
        series.pause(shopId, existing.id(), new FixedAppointmentActionRequest(firstPausedDate));
        series.resume(shopId, existing.id(), new FixedAppointmentActionRequest(resumeDate));

        org.mockito.Mockito.clearInvocations(seriesRepository, activeWindows, exceptions);
        var created = createWeeklySeriesAt(gapDate, gapDate, LocalTime.of(11, 0));

        assertNotNull(created.id());
        verify(seriesRepository, times(1)).findPotentialConflictCandidates(
                org.mockito.ArgumentMatchers.eq(barberId),
                org.mockito.ArgumentMatchers.eq(com.barbersaas.fixedappointments.model.FixedAppointmentSeriesStatus.ACTIVE),
                org.mockito.ArgumentMatchers.any(LocalDate.class),
                org.mockito.ArgumentMatchers.any(LocalDate.class),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.eq(FixedAppointmentExceptionType.OVERRIDE));
        verify(activeWindows, never()).findBySeriesIdInOrderBySeriesIdAscStartsOnAsc(
                org.mockito.ArgumentMatchers.anyCollection());
        verify(exceptions, never()).findBySeriesIdInOrderBySeriesIdAscOriginalOccurrenceDateAsc(
                org.mockito.ArgumentMatchers.anyCollection());
    }

    @Test
    void routineMaterializationKeepsItsPerOccurrenceFixedReservationCheck() {
        var created = createWeeklySeries(startDate, startDate);
        var materialized = appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                created.id(), startDate).orElseThrow();
        appointments.delete(materialized);
        appointments.flush();
        org.mockito.Mockito.clearInvocations(reservations);

        series.materializeSeries(created.id());

        verify(reservations, times(1)).hasConflict(
                org.mockito.ArgumentMatchers.eq(barberId),
                org.mockito.ArgumentMatchers.eq(startDate.atTime(11, 0)),
                org.mockito.ArgumentMatchers.eq(startDate.atTime(11, 30)),
                org.mockito.ArgumentMatchers.eq(created.id()));
        assertTrue(appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                created.id(), startDate).isPresent());
    }

    @Test
    void materializationOutsideTheValidated400YearWindowKeepsItsConflictCheck() {
        var created = createWeeklySeries(startDate, startDate.plusWeeks(3));
        var materialized = appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                created.id(), startDate).orElseThrow();
        appointments.delete(materialized);
        appointments.flush();
        series.pause(shopId, created.id(), new FixedAppointmentActionRequest(startDate));
        org.mockito.Mockito.clearInvocations(reservations);

        series.resume(shopId, created.id(), new FixedAppointmentActionRequest(startDate.minusYears(500)));

        verify(reservations, times(1)).hasConflict(
                org.mockito.ArgumentMatchers.eq(barberId),
                org.mockito.ArgumentMatchers.eq(startDate.atTime(11, 0)),
                org.mockito.ArgumentMatchers.eq(startDate.atTime(11, 30)),
                org.mockito.ArgumentMatchers.eq(created.id()));
        assertTrue(appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                created.id(), startDate).isPresent());
    }

    @Test
    void concurrentPublicBookingAndFixedSeriesCreationLeaveOneReservation() throws Exception {
        LocalDateTime slot = startDate.atTime(11, 0);
        CreateAppointmentRequest publicRequest = new CreateAppointmentRequest(
                customerId, List.of(serviceId), slot, null);
        TestTransaction.flagForCommit();
        TestTransaction.end();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> publicBooking = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    appointmentService.create(barberId, publicRequest);
                    return true;
                } catch (BusinessException expectedConflict) {
                    return false;
                }
            });
            Future<Boolean> fixedSeries = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    createWeeklySeries(startDate, startDate);
                    return true;
                } catch (BusinessException expectedConflict) {
                    return false;
                }
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            assertTrue(publicBooking.get(30, TimeUnit.SECONDS)
                    ^ fixedSeries.get(30, TimeUnit.SECONDS));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM appointments WHERE barber_id = ? "
                    + "AND appointment_date_time = ? AND status = 'SCHEDULED'", Integer.class, barberId, slot));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void monthlyWeekdaySeriesPersistsItsRuleAndMaterializesTheSelectedWeekday() {
        LocalDate firstOccurrence = secondFridayOnOrAfter(startDate);
        LocalDate end = firstOccurrence.plusMonths(2);
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.MONTHLY_WEEKDAY, DayOfWeek.FRIDAY, null,
                FixedAppointmentWeekdayOrdinal.SECOND, LocalTime.of(11, 0), firstOccurrence, end, List.of()));

        assertEquals(FixedAppointmentRecurrence.MONTHLY_WEEKDAY, created.recurrence());
        assertEquals(FixedAppointmentWeekdayOrdinal.SECOND, created.weekdayOrdinal());
        assertEquals(DayOfWeek.FRIDAY, created.dayOfWeek());
        assertEquals(firstOccurrence, created.nextOccurrence().toLocalDate());

        var materialized = appointments
                .findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                        created.id(), firstOccurrence.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).toList();
        assertFalse(materialized.isEmpty());
        assertTrue(materialized.stream().allMatch(item -> item.getAppointmentDateTime().getDayOfWeek() == DayOfWeek.FRIDAY));
        assertTrue(materialized.stream().allMatch(item -> item.getAppointmentDateTime().getDayOfMonth() >= 8
                && item.getAppointmentDateTime().getDayOfMonth() <= 14));
    }

    @Test
    void monthlyWeekdayConflictRemainsVisibleAndCanBeExplicitlySkipped() {
        LocalDate conflictingDate = secondFridayOnOrAfter(startDate);
        CreateAppointmentRequest appointmentRequest = new CreateAppointmentRequest(
                customerId, List.of(serviceId), conflictingDate.atTime(11, 0), null);
        appointmentService.create(barberId, appointmentRequest);

        var conflictingRequest = new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.MONTHLY_WEEKDAY, DayOfWeek.FRIDAY, null,
                FixedAppointmentWeekdayOrdinal.SECOND, LocalTime.of(11, 0), conflictingDate,
                conflictingDate, List.of());
        BusinessException conflict = assertThrows(BusinessException.class,
                () -> series.create(shopId, conflictingRequest));
        assertTrue(conflict.getMessage().contains(conflictingDate.toString()));

        var resolved = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.MONTHLY_WEEKDAY, DayOfWeek.FRIDAY, null,
                FixedAppointmentWeekdayOrdinal.SECOND, LocalTime.of(11, 0), conflictingDate,
                conflictingDate, List.of(new FixedAppointmentOccurrenceResolution(
                        conflictingDate, FixedAppointmentExceptionType.SKIPPED, null))));

        assertEquals(0, resolved.scheduledAppointmentsPreserved());
        assertTrue(appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                resolved.id(), conflictingDate).isEmpty());
        assertEquals(AppointmentStatus.SCHEDULED, appointments.findById(
                appointments.findByBarberIdAndAppointmentDateTimeBetween(barberId,
                        conflictingDate.atStartOfDay(), conflictingDate.plusDays(1).atStartOfDay()).get(0).getId())
                .orElseThrow().getStatus());
    }

    @Test
    void distantScheduleBlockConflictsWithARecurringOccurrence() {
        LocalDate conflictDate = startDate.plusYears(250)
                .with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
        UUID scheduleId = jdbc.queryForObject("SELECT id FROM barber_schedules WHERE barber_id = ?",
                UUID.class, barberId);
        jdbc.update("INSERT INTO schedule_blocks(id,barber_schedule_id,start_date_time,end_date_time,created_at,origin) "
                        + "VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, 'GENERAL')",
                UUID.randomUUID(), scheduleId, conflictDate.atTime(11, 10), conflictDate.atTime(11, 20));

        BusinessException conflict = assertThrows(BusinessException.class, () -> series.create(shopId,
                new FixedAppointmentSeriesRequest(barberId, "Fixture customer", "11987654322", List.of(serviceId),
                        FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                        LocalTime.of(11, 0), startDate, null, List.of())));

        assertTrue(conflict.getMessage().contains(conflictDate.toString()));
        assertTrue(conflict.getMessage().contains("bloqueio"));
    }

    @Test
    void distantScheduledAppointmentIsFoundByTheTargetedValidationQuery() {
        LocalDate conflictDate = startDate.plusYears(250)
                .with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
        jdbc.update("INSERT INTO appointments(id,customer_id,barber_id,total_price,appointment_date_time,status,notes,created_at,reserved_duration_minutes) "
                        + "VALUES (?, ?, ?, 50, ?, 'SCHEDULED', 'fixture', CURRENT_TIMESTAMP, 30)",
                UUID.randomUUID(), customerId, barberId, conflictDate.atTime(11, 0));

        BusinessException conflict = assertThrows(BusinessException.class, () -> series.create(shopId,
                new FixedAppointmentSeriesRequest(barberId, "Fixture customer", "11987654322", List.of(serviceId),
                        FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                        LocalTime.of(11, 0), startDate, null, List.of())));

        assertTrue(conflict.getMessage().contains(conflictDate.toString()));
        assertTrue(conflict.getMessage().contains("agendamento confirmado"));
    }

    @Test
    void manualCustomTimeIsValidatedAgainstTheStoredSlotSet() {
        UUID mondayScheduleId = jdbc.queryForObject("SELECT ws.id FROM weekly_schedule ws "
                + "JOIN barber_schedules bs ON bs.id = ws.barber_schedule_id "
                + "WHERE bs.barber_id = ? AND ws.day_of_week = 'MONDAY'", UUID.class, barberId);
        jdbc.update("INSERT INTO weekly_schedule_slots(weekly_schedule_id,slot_time) VALUES (?, '11:17')",
                mondayScheduleId);

        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 17), startDate, startDate.plusWeeks(2), List.of()));

        assertEquals("ACTIVE", created.status().name());
        assertTrue(appointments.findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                created.id(), startDate.atStartOfDay()).stream()
                .allMatch(item -> item.getAppointmentDateTime().toLocalTime().equals(LocalTime.of(11, 17))));
    }

    @Test
    void futureRuleEditPreviewsThenMovesOnlyFutureMaterializedAppointments() {
        LocalDate end = startDate.plusWeeks(3);
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), startDate, end, List.of()));
        var before = appointments
                .findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                        created.id(), startDate.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).toList();
        assertEquals(4, before.size());

        var edit = new FixedAppointmentSeriesEditRequest(startDate, FixedAppointmentRecurrence.WEEKLY,
                DayOfWeek.TUESDAY, null, LocalTime.of(11, 0), end.plusWeeks(1), List.of(serviceId));
        var preview = series.previewEdit(shopId, created.id(), edit);
        assertEquals(4, preview.appointments().size());
        assertEquals(startDate.plusDays(1).atTime(11, 0), preview.appointments().get(0).proposedDateTime());

        series.confirmEdit(shopId, created.id(), new FixedAppointmentSeriesConfirmRequest(
                edit, preview.previewToken(), List.of()));

        var after = appointments
                .findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                        created.id(), startDate.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).toList();
        assertEquals(4, after.size());
        assertEquals(before.stream().map(item -> item.getId()).toList(),
                after.stream().map(item -> item.getId()).toList());
        assertTrue(after.stream().allMatch(item -> item.getAppointmentDateTime().getDayOfWeek() == DayOfWeek.TUESDAY));
        assertTrue(after.stream().allMatch(item -> item.getReservedDurationMinutes() == 30));
    }

    @Test
    void futureRuleEditDoesNotRevalidateEachDestinationAgainstAllFixedSeries() {
        LocalDate end = startDate.plusWeeks(3);
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), startDate, end, List.of()));
        var edit = new FixedAppointmentSeriesEditRequest(startDate, FixedAppointmentRecurrence.WEEKLY,
                DayOfWeek.TUESDAY, null, LocalTime.of(11, 0), end.plusWeeks(1), List.of(serviceId));
        var preview = series.previewEdit(shopId, created.id(), edit);
        var confirmation = new FixedAppointmentSeriesConfirmRequest(edit, preview.previewToken(), List.of());
        org.mockito.Mockito.clearInvocations(reservations);

        series.confirmEdit(shopId, created.id(), confirmation);

        verify(reservations, never()).hasConflict(
                org.mockito.ArgumentMatchers.eq(barberId),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.any(UUID.class));
    }

    @Test
    void futureRuleEditRejectsConflictAtOneDestinationBeforeMovingAnyOccurrence() {
        LocalDate end = startDate.plusWeeks(3);
        var created = createWeeklySeries(startDate, end);
        LocalDateTime occupiedDestination = startDate.plusWeeks(1).plusDays(1).atTime(11, 0);
        appointmentService.create(barberId, new CreateAppointmentRequest(
                customerId, List.of(serviceId), occupiedDestination, null));
        var edit = new FixedAppointmentSeriesEditRequest(startDate, FixedAppointmentRecurrence.WEEKLY,
                DayOfWeek.TUESDAY, null, LocalTime.of(11, 0), end.plusWeeks(1), List.of(serviceId));

        assertThrows(BusinessException.class, () -> series.previewEdit(shopId, created.id(), edit));

        var unchanged = appointments
                .findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                        created.id(), startDate.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).toList();
        assertEquals(4, unchanged.size());
        assertTrue(unchanged.stream().allMatch(item -> item.getAppointmentDateTime().getDayOfWeek() == DayOfWeek.MONDAY));
        assertEquals(AppointmentStatus.SCHEDULED, appointments
                .findByBarberIdAndAppointmentDateTimeBetween(barberId,
                        occupiedDestination, occupiedDestination.plusMinutes(30)).stream()
                .filter(item -> item.getAppointmentDateTime().equals(occupiedDestination))
                .findFirst().orElseThrow().getStatus());
    }

    @Test
    void futureRuleEditRejectsConflictWithAnotherSeriesBeforeMovingAnyOccurrence() {
        LocalDate end = startDate.plusWeeks(3);
        var movingSeries = createWeeklySeries(startDate, end);
        var existingTuesdaySeries = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Another fixture customer", "11987654323", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.TUESDAY, null,
                LocalTime.of(11, 0), startDate.plusDays(1), end.plusDays(1), List.of()));
        var edit = new FixedAppointmentSeriesEditRequest(startDate, FixedAppointmentRecurrence.WEEKLY,
                DayOfWeek.TUESDAY, null, LocalTime.of(11, 0), end.plusWeeks(1), List.of(serviceId));

        assertThrows(BusinessException.class, () -> series.previewEdit(shopId, movingSeries.id(), edit));

        assertEquals(4, scheduledCount(movingSeries.id()));
        assertEquals(4, scheduledCount(existingTuesdaySeries.id()));
        assertTrue(appointments.findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                movingSeries.id(), startDate.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED)
                .allMatch(item -> item.getAppointmentDateTime().getDayOfWeek() == DayOfWeek.MONDAY));
    }

    @Test
    void futureRulePreviewTreatsUnmatchedConfirmedAppointmentsAsConflicts() {
        var created = createWeeklySeries(startDate, null);
        LocalDate unmatchedOriginalDate = startDate.plusWeeks(4);
        LocalDateTime conflictingDestination = unmatchedOriginalDate.plusDays(1).atTime(11, 0);
        insertAppointmentForFixedSeries(created.id(), unmatchedOriginalDate, conflictingDestination);
        var edit = new FixedAppointmentSeriesEditRequest(startDate, FixedAppointmentRecurrence.WEEKLY,
                DayOfWeek.TUESDAY, null, LocalTime.of(11, 0), null, List.of(serviceId));

        assertThrows(BusinessException.class, () -> series.previewEdit(shopId, created.id(), edit));

        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM appointments WHERE fixed_appointment_series_id = ? "
                + "AND fixed_original_occurrence_date = ? AND appointment_date_time = ? AND status = 'SCHEDULED'",
                Integer.class, created.id(), unmatchedOriginalDate, conflictingDestination));
    }

    @Test
    void futureRuleEditRejectsMovingAnAppointmentIntoThePast() {
        LocalDate today = LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo"));
        DayOfWeek todayWeekday = today.getDayOfWeek();
        UUID weeklyId = jdbc.queryForObject("SELECT ws.id FROM weekly_schedule ws "
                + "JOIN barber_schedules bs ON bs.id = ws.barber_schedule_id "
                + "WHERE bs.barber_id = ? AND ws.day_of_week = ?", UUID.class, barberId, todayWeekday.name());
        jdbc.update("UPDATE weekly_schedule SET start_time = '00:00', end_time = '23:59' WHERE id = ?", weeklyId);
        jdbc.update("INSERT INTO weekly_schedule_slots(weekly_schedule_id, slot_time) VALUES (?, '00:00'), (?, '23:00')",
                weeklyId, weeklyId);
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, todayWeekday, null,
                LocalTime.of(23, 0), today, today, List.of()));
        if (appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(created.id(), today).isEmpty()) {
            insertAppointmentForFixedSeries(created.id(), today, today.atTime(23, 0));
        }
        var edit = new FixedAppointmentSeriesEditRequest(today, FixedAppointmentRecurrence.WEEKLY,
                todayWeekday, null, LocalTime.MIDNIGHT, today, List.of(serviceId));

        assertThrows(BusinessException.class, () -> series.previewEdit(shopId, created.id(), edit));

        assertEquals(today.atTime(23, 0), appointments
                .findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(created.id(), today)
                .orElseThrow().getAppointmentDateTime());
    }

    @Test
    void concurrentPublicBookingAndFutureRuleEditLeaveOnlyOneDestinationReservation() throws Exception {
        LocalDate end = startDate.plusWeeks(3);
        var created = createWeeklySeries(startDate, end);
        LocalDateTime destination = startDate.plusDays(1).atTime(11, 0);
        var edit = new FixedAppointmentSeriesEditRequest(startDate, FixedAppointmentRecurrence.WEEKLY,
                DayOfWeek.TUESDAY, null, LocalTime.of(11, 0), end.plusWeeks(1), List.of(serviceId));
        var preview = series.previewEdit(shopId, created.id(), edit);
        var confirmation = new FixedAppointmentSeriesConfirmRequest(edit, preview.previewToken(), List.of());
        CreateAppointmentRequest publicRequest = new CreateAppointmentRequest(
                customerId, List.of(serviceId), destination, null);
        TestTransaction.flagForCommit();
        TestTransaction.end();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> editResult = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    series.confirmEdit(shopId, created.id(), confirmation);
                    return true;
                } catch (BusinessException expectedConflict) {
                    return false;
                }
            });
            Future<Boolean> publicResult = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    appointmentService.create(barberId, publicRequest);
                    return true;
                } catch (BusinessException expectedConflict) {
                    return false;
                }
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            boolean editSucceeded = editResult.get(30, TimeUnit.SECONDS);
            boolean publicSucceeded = publicResult.get(30, TimeUnit.SECONDS);
            assertTrue(editSucceeded ^ publicSucceeded);

            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM appointments WHERE barber_id = ? "
                    + "AND appointment_date_time = ? AND status = 'SCHEDULED'", Integer.class, barberId, destination));
            assertEquals(editSucceeded ? created.id() : null, jdbc.queryForObject(
                    "SELECT fixed_appointment_series_id FROM appointments WHERE barber_id = ? "
                            + "AND appointment_date_time = ? AND status = 'SCHEDULED'",
                    UUID.class, barberId, destination));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void failedFutureRuleEditRollsBackEveryMovedOccurrence() {
        LocalDate end = startDate.plusWeeks(3);
        var created = createWeeklySeries(startDate, end);
        var edit = new FixedAppointmentSeriesEditRequest(startDate, FixedAppointmentRecurrence.WEEKLY,
                DayOfWeek.TUESDAY, null, LocalTime.of(11, 0), end.plusWeeks(1), List.of(serviceId));
        var preview = series.previewEdit(shopId, created.id(), edit);
        var confirmation = new FixedAppointmentSeriesConfirmRequest(edit, preview.previewToken(), List.of());
        org.mockito.Mockito.doThrow(new IllegalStateException("forced rollback"))
                .when(seriesRepository).saveAndFlush(
                        org.mockito.ArgumentMatchers.any(com.barbersaas.fixedappointments.entity.FixedAppointmentSeriesEntity.class));
        TestTransaction.flagForCommit();
        TestTransaction.end();

        assertThrows(IllegalStateException.class,
                () -> series.confirmEdit(shopId, created.id(), confirmation));

        assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM appointments WHERE fixed_appointment_series_id = ? "
                        + "AND extract(isodow from appointment_date_time) = 1", Integer.class, created.id()));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM appointments WHERE fixed_appointment_series_id = ? "
                        + "AND extract(isodow from appointment_date_time) = 2", Integer.class, created.id()));
    }

    @Test
    void futureRuleEditLeavesOccurrencesBeforeEffectiveDateUntouched() {
        LocalDate end = startDate.plusWeeks(3);
        var created = createWeeklySeries(startDate, end);
        LocalDate effectiveFrom = startDate.plusWeeks(1);
        var edit = new FixedAppointmentSeriesEditRequest(effectiveFrom, FixedAppointmentRecurrence.WEEKLY,
                DayOfWeek.TUESDAY, null, LocalTime.of(11, 0), end.plusWeeks(1), List.of(serviceId));
        var preview = series.previewEdit(shopId, created.id(), edit);

        series.confirmEdit(shopId, created.id(), new FixedAppointmentSeriesConfirmRequest(
                edit, preview.previewToken(), List.of()));

        var allScheduled = appointments
                .findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                        created.id(), startDate.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).toList();
        assertEquals(4, allScheduled.size());
        assertEquals(startDate.atTime(11, 0), allScheduled.get(0).getAppointmentDateTime());
        assertEquals(startDate, allScheduled.get(0).getFixedOriginalOccurrenceDate());
        assertTrue(allScheduled.subList(1, allScheduled.size()).stream()
                .allMatch(item -> item.getAppointmentDateTime().getDayOfWeek() == DayOfWeek.TUESDAY));
    }

    @Test
    void futureRuleEditRequiresPreviewAndPreservesUnmatchedConfirmedAppointments() {
        LocalDate end = startDate.plusWeeks(3);
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), startDate, end, List.of()));
        LocalDate effectiveFrom = startDate.plusWeeks(1);
        var edit = new FixedAppointmentSeriesEditRequest(effectiveFrom, FixedAppointmentRecurrence.WEEKLY,
                DayOfWeek.MONDAY, null, LocalTime.of(11, 0), effectiveFrom, List.of(serviceId));
        var preview = series.previewEdit(shopId, created.id(), edit);
        assertEquals(3, preview.appointments().size());
        List<UUID> detached = preview.appointments().stream()
                .filter(change -> change.proposedDateTime() == null)
                .map(change -> change.appointmentId()).toList();
        assertEquals(2, detached.size());

        series.confirmEdit(shopId, created.id(), new FixedAppointmentSeriesConfirmRequest(
                edit, preview.previewToken(), detached));
        assertEquals(1, appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDateGreaterThanEqualOrderByFixedOriginalOccurrenceDateAsc(
                created.id(), effectiveFrom).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).count());
        assertEquals(2, detached.stream().map(id -> appointments.findById(id).orElseThrow())
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED
                        && item.getFixedAppointmentSeriesId() == null).count());
    }

    @Test
    void staleFutureRulePreviewIsRejected() {
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), startDate, startDate.plusWeeks(2), List.of()));
        var edit = new FixedAppointmentSeriesEditRequest(startDate, FixedAppointmentRecurrence.WEEKLY,
                DayOfWeek.TUESDAY, null, LocalTime.of(11, 0), startDate.plusWeeks(2), List.of(serviceId));
        var preview = series.previewEdit(shopId, created.id(), edit);
        assertThrows(BusinessException.class, () -> series.confirmEdit(shopId, created.id(),
                new FixedAppointmentSeriesConfirmRequest(edit, "not-the-preview-token", List.of())));
    }

    @Test
    void changingDefaultDurationPreservesConfirmedSnapshotsAndUpdatesLogicalReservations() {
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), startDate, null, List.of()));
        var confirmedBefore = appointments
                .findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                        created.id(), startDate.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).toList();

        var schedule = weeklyScheduleService.getWeeklySchedule(barberId).getWeeklySchedule();
        schedule.stream().filter(day -> day.getDayOfWeek() == DayOfWeek.MONDAY)
                .forEach(day -> day.setDefaultDurationMinutes(45));
        weeklyScheduleService.updateWeeklySchedule(barberId, new WeeklyScheduleRequest(schedule));

        assertTrue(confirmedBefore.stream().allMatch(item -> item.getReservedDurationMinutes() == 30));
        LocalDate logicalDate = startDate.plusWeeks(5);
        var futureReservation = reservations.reservations(barberId, logicalDate, logicalDate, null);
        assertEquals(1, futureReservation.size());
        assertEquals(logicalDate.atTime(11, 45), futureReservation.get(0).end());
    }

    @Test
    void oneDateOverrideIsIndependentIdempotentAndCannotJoinAnticipation() {
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), startDate, startDate.plusWeeks(3), List.of()));
        LocalDate replacementDate = startDate.plusDays(1);

        series.overrideOccurrence(shopId, created.id(), startDate,
                new FixedAppointmentOverrideRequest(replacementDate.atTime(11, 0)));

        var moved = appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(created.id(), startDate)
                .orElseThrow();
        var sibling = appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                created.id(), startDate.plusWeeks(1)).orElseThrow();
        assertEquals(replacementDate.atTime(11, 0), moved.getAppointmentDateTime());
        assertEquals(startDate.plusWeeks(1).atTime(11, 0), sibling.getAppointmentDateTime());
        assertTrue(reservations.reservations(barberId, startDate, startDate, null).isEmpty());
        assertEquals(1, reservations.reservations(barberId, replacementDate, replacementDate, null).size());

        CreateAvailabilityInterestRequest interestRequest = new CreateAvailabilityInterestRequest();
        interestRequest.setAppointmentId(moved.getId());
        assertThrows(BusinessException.class,
                () -> availabilityInterests.create(customerId, interestRequest));

        series.materializeSeries(created.id());
        series.materializeSeries(created.id());
        assertEquals(4, appointments.findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                created.id(), startDate.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).count());
    }

    @Test
    void overridePublishesReleasedOriginalSlotOnlyAfterCommit() {
        var created = createWeeklySeries(startDate, startDate.plusWeeks(2));
        LocalDateTime original = startDate.atTime(11, 0);
        LocalDateTime replacement = startDate.plusDays(1).atTime(11, 0);

        series.overrideOccurrence(shopId, created.id(), startDate,
                new FixedAppointmentOverrideRequest(replacement));

        AvailableSlotEntity availableSlot = availableSlots.findByBarberIdAndAvailableDateTime(barberId, original)
                .orElseThrow();
        assertTrue(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(11, 0)));
        verify(availabilityPushNotifier, never()).notifyEligibleCustomers(
                org.mockito.ArgumentMatchers.any(AvailableSlotCreatedEvent.class));

        TestTransaction.flagForCommit();
        TestTransaction.end();

        verify(availabilityPushNotifier, times(1)).notifyEligibleCustomers(argThat(event ->
                event.barberId().equals(barberId)
                        && event.availableDateTime().equals(original)
                        && event.availableSlotId().equals(availableSlot.getId())));
    }

    @Test
    void overrideDoesNotPublishWhenBlockKeepsOriginalSlotUnavailable() {
        var created = createWeeklySeries(startDate, startDate.plusWeeks(2));
        LocalDateTime original = startDate.atTime(11, 0);
        UUID scheduleId = jdbc.queryForObject("SELECT id FROM barber_schedules WHERE barber_id = ?",
                UUID.class, barberId);
        jdbc.update("""
                INSERT INTO schedule_blocks
                    (id, barber_schedule_id, start_date_time, end_date_time, reason, created_at, origin)
                VALUES (?, ?, ?, ?, 'test block', CURRENT_TIMESTAMP, 'GENERAL')
                """, UUID.randomUUID(), scheduleId, original.minusMinutes(5), original.plusMinutes(5));

        series.overrideOccurrence(shopId, created.id(), startDate,
                new FixedAppointmentOverrideRequest(startDate.plusDays(1).atTime(11, 0)));

        assertFalse(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(11, 0)));
        assertTrue(availableSlots.findByBarberIdAndAvailableDateTime(barberId, original).isEmpty());
        TestTransaction.flagForCommit();
        TestTransaction.end();
        verify(availabilityPushNotifier, never()).notifyEligibleCustomers(
                org.mockito.ArgumentMatchers.any(AvailableSlotCreatedEvent.class));
    }

    @Test
    void rollbackDoesNotPersistReleasedSlotOrRunAfterCommitNotifier() {
        var created = createWeeklySeries(startDate, startDate.plusWeeks(2));
        LocalDateTime original = startDate.atTime(11, 0);

        series.overrideOccurrence(shopId, created.id(), startDate,
                new FixedAppointmentOverrideRequest(startDate.plusDays(1).atTime(11, 0)));

        assertTrue(availableSlots.findByBarberIdAndAvailableDateTime(barberId, original).isPresent());
        TestTransaction.flagForRollback();
        TestTransaction.end();

        assertTrue(availableSlots.findByBarberIdAndAvailableDateTime(barberId, original).isEmpty());
        verify(availabilityPushNotifier, never()).notifyEligibleCustomers(
                org.mockito.ArgumentMatchers.any(AvailableSlotCreatedEvent.class));
    }

    @Test
    void repeatingSameOverrideDoesNotPublishDuplicateReleaseEvent() {
        var created = createWeeklySeries(startDate, startDate.plusWeeks(2));
        LocalDateTime original = startDate.atTime(11, 0);
        LocalDateTime replacement = startDate.plusDays(1).atTime(11, 0);
        var request = new FixedAppointmentOverrideRequest(replacement);

        series.overrideOccurrence(shopId, created.id(), startDate, request);
        series.overrideOccurrence(shopId, created.id(), startDate, request);

        TestTransaction.flagForCommit();
        TestTransaction.end();

        assertTrue(availableSlots.findByBarberIdAndAvailableDateTime(barberId, original).isPresent());
        verify(availabilityPushNotifier, times(1)).notifyEligibleCustomers(argThat(event ->
                event.availableDateTime().equals(original)));
    }

    @Test
    void blockingFixedAppointmentIsRejectedAndRemovingAnotherBlockRestoresAvailability() {
        createWeeklySeries(startDate, startDate);
        LocalDateTime fixedStart = startDate.atTime(11, 0);

        assertThrows(BusinessException.class, () -> scheduleExtraSlotService.create(barberId,
                new ScheduleExtraSlotRequest(fixedStart.plusMinutes(15))));
        assertThrows(BusinessException.class, () -> scheduleBlockService.create(barberId,
                new CreateScheduleBlockRequest(fixedStart.plusMinutes(10), fixedStart.plusMinutes(20), "overlap")));
        assertFalse(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(11, 0)));
        var fixedRow = appointmentService.getDailyAgenda(barberId, startDate).getSlots().stream()
                .filter(slot -> slot.getDateTime().equals(fixedStart)).findFirst().orElseThrow();
        assertEquals(DailyAgendaSlotStatus.OCCUPIED, fixedRow.getStatus());
        assertEquals(AppointmentStatus.SCHEDULED, fixedRow.getAppointmentStatus());
        assertTrue(fixedRow.isFixedAppointment());

        addManualSlot(DayOfWeek.MONDAY, LocalTime.of(12, 0));
        assertTrue(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(12, 0)));
        var block = scheduleBlockService.create(barberId, new CreateScheduleBlockRequest(
                startDate.atTime(12, 5), startDate.atTime(12, 10), "temporary"));
        assertFalse(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(12, 0)));
        scheduleBlockService.delete(barberId, block.getId());
        assertTrue(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(12, 0)));
        assertEquals(AppointmentStatus.SCHEDULED,
                appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                        seriesIdFor(startDate), startDate).orElseThrow().getStatus());
    }

    @Test
    void nonConflictingExtraOnFixedAppointmentDateAppearsConsistentlyAndCanBeRemoved() {
        var created = createWeeklySeries(startDate, startDate);
        LocalTime extraTime = LocalTime.of(12, 0);
        var extra = scheduleExtraSlotService.create(barberId,
                new ScheduleExtraSlotRequest(startDate.atTime(extraTime)));

        assertFalse(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(11, 0)));
        assertTrue(appointmentService.getAvailableSlots(barberId, startDate).contains(extraTime));
        var agenda = appointmentService.getDailyAgenda(barberId, startDate).getSlots();
        var fixedRow = agenda.stream().filter(slot -> slot.getDateTime().equals(startDate.atTime(11, 0)))
                .findFirst().orElseThrow();
        var extraRow = agenda.stream().filter(slot -> slot.getDateTime().equals(startDate.atTime(extraTime)))
                .findFirst().orElseThrow();
        assertNotNull(fixedRow.getAppointmentId());
        assertEquals(created.id(), appointments.findById(fixedRow.getAppointmentId()).orElseThrow()
                .getFixedAppointmentSeriesId());
        assertEquals(DailyAgendaSlotStatus.OCCUPIED, fixedRow.getStatus());
        assertEquals(DailyAgendaSlotStatus.FREE, extraRow.getStatus());
        assertEquals("EXTRA", extraRow.getSource());

        scheduleExtraSlotService.delete(barberId, extra.id());
        assertFalse(appointmentService.getAvailableSlots(barberId, startDate).contains(extraTime));
        assertEquals(AppointmentStatus.SCHEDULED,
                appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                        created.id(), startDate).orElseThrow().getStatus());
    }

    @Test
    void anExtraCreatedBeforeTheSeriesCannotOverlapAFixedReservation() {
        var extra = scheduleExtraSlotService.create(barberId,
                new ScheduleExtraSlotRequest(startDate.atTime(11, 15)));

        BusinessException conflict = assertThrows(BusinessException.class,
                () -> createWeeklySeries(startDate, startDate));

        assertTrue(conflict.getMessage().contains("conflit"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM schedule_extra_slots WHERE id = ?",
                Integer.class, extra.id()));
        assertEquals(0, appointments.findByBarberIdAndAppointmentDateTimeBetween(barberId,
                startDate.atStartOfDay(), startDate.plusDays(1).atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).count());
        assertTrue(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(11, 15)));
        var extraRow = appointmentService.getDailyAgenda(barberId, startDate).getSlots().stream()
                .filter(slot -> slot.getDateTime().equals(startDate.atTime(11, 15))).findFirst().orElseThrow();
        assertEquals(DailyAgendaSlotStatus.FREE, extraRow.getStatus());
        assertEquals("EXTRA", extraRow.getSource());
    }

    @Test
    void anExtraAtANonOverlappingTimeOnTheSameDateCanCoexistWithAFixedSeries() {
        var extra = scheduleExtraSlotService.create(barberId,
                new ScheduleExtraSlotRequest(startDate.atTime(11, 45)));

        var created = createWeeklySeries(startDate, startDate);

        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM schedule_extra_slots WHERE id = ?",
                Integer.class, extra.id()));
        assertEquals(AppointmentStatus.SCHEDULED,
                appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                        created.id(), startDate).orElseThrow().getStatus());
        assertFalse(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(11, 0)));
        assertTrue(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(11, 45)));
        var extraRow = appointmentService.getDailyAgenda(barberId, startDate).getSlots().stream()
                .filter(slot -> slot.getDateTime().equals(startDate.atTime(11, 45))).findFirst().orElseThrow();
        assertEquals(DailyAgendaSlotStatus.FREE, extraRow.getStatus());
        assertEquals("EXTRA", extraRow.getSource());
    }

    @Test
    void anExtraOnAnotherDateDoesNotConflictWithTheFixedSeries() {
        LocalDate extraDate = startDate.plusDays(1);
        var extra = scheduleExtraSlotService.create(barberId,
                new ScheduleExtraSlotRequest(extraDate.atTime(11, 15)));

        var created = createWeeklySeries(startDate, startDate);

        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM schedule_extra_slots WHERE id = ?",
                Integer.class, extra.id()));
        assertEquals(AppointmentStatus.SCHEDULED,
                appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                        created.id(), startDate).orElseThrow().getStatus());
        assertTrue(appointmentService.getAvailableSlots(barberId, extraDate).contains(LocalTime.of(11, 15)));
        var extraRow = appointmentService.getDailyAgenda(barberId, extraDate).getSlots().stream()
                .filter(slot -> slot.getDateTime().equals(extraDate.atTime(11, 15))).findFirst().orElseThrow();
        assertEquals(DailyAgendaSlotStatus.FREE, extraRow.getStatus());
        assertEquals("EXTRA", extraRow.getSource());
    }

    @Test
    void deletingAnExtraThatOverlapsAFixedReservationIsRejectedAndPreservesTheExtra() {
        var created = createWeeklySeries(startDate, startDate);
        UUID scheduleId = jdbc.queryForObject("SELECT id FROM barber_schedules WHERE barber_id = ?",
                UUID.class, barberId);
        UUID extraId = UUID.randomUUID();
        LocalDateTime overlappingExtra = startDate.atTime(11, 15);
        jdbc.update("INSERT INTO schedule_extra_slots(id, barber_schedule_id, slot_date_time, created_at, duration_minutes) "
                        + "VALUES (?, ?, ?, CURRENT_TIMESTAMP, 30)", extraId, scheduleId, overlappingExtra);

        assertThrows(BusinessException.class, () -> scheduleExtraSlotService.delete(barberId, extraId));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM schedule_extra_slots WHERE id = ?",
                Integer.class, extraId));
        assertEquals(AppointmentStatus.SCHEDULED,
                appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                        created.id(), startDate).orElseThrow().getStatus());
    }

    @Test
    void weeklyGridCannotRemoveAConfirmedFixedStartAndAdminAgendaKeepsItVisible() {
        var created = createWeeklySeries(startDate, startDate);
        var days = new java.util.ArrayList<>(weeklyScheduleService.getWeeklySchedule(barberId).getWeeklySchedule());
        days.stream().filter(day -> day.getDayOfWeek() == DayOfWeek.MONDAY).findFirst().orElseThrow()
                .setSlots(List.of(LocalTime.of(12, 0)));

        assertThrows(BusinessException.class,
                () -> weeklyScheduleService.updateWeeklySchedule(barberId, new WeeklyScheduleRequest(days)));

        assertTrue(weeklyScheduleService.getSlots(barberId, DayOfWeek.MONDAY).contains(LocalTime.of(11, 0)));
        assertEquals(AppointmentStatus.SCHEDULED,
                appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                        created.id(), startDate).orElseThrow().getStatus());
        var agendaRow = appointmentService.getDailyAgenda(barberId, startDate).getSlots().stream()
                .filter(slot -> slot.getDateTime().equals(startDate.atTime(11, 0))).findFirst().orElseThrow();
        assertEquals(DailyAgendaSlotStatus.OCCUPIED, agendaRow.getStatus());
        assertEquals(created.id(), appointments.findById(agendaRow.getAppointmentId()).orElseThrow()
                .getFixedAppointmentSeriesId());
        assertFalse(appointmentService.getAvailableSlots(barberId, startDate).contains(LocalTime.of(11, 0)));
    }

    @Test
    void aSeriesCannotBeReadThroughAnotherBarbershop() {
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), startDate, startDate.plusWeeks(1), List.of()));

        assertThrows(NotFoundException.class, () -> series.get(UUID.randomUUID(), created.id()));
    }

    @Test
    void pauseResumeAndEndPreserveAlreadyConfirmedOccurrences() {
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), startDate, startDate.plusWeeks(3), List.of()));

        series.pause(shopId, created.id(), new FixedAppointmentActionRequest(startDate.plusWeeks(1)));
        assertEquals("PAUSED", series.get(shopId, created.id()).status().name());
        assertEquals(4, scheduledCount(created.id()));

        series.resume(shopId, created.id(), new FixedAppointmentActionRequest(startDate.plusWeeks(1)));
        assertEquals("ACTIVE", series.get(shopId, created.id()).status().name());
        series.materializeSeries(created.id());
        assertEquals(4, scheduledCount(created.id()));

        series.end(shopId, created.id(), new FixedAppointmentActionRequest(startDate));
        assertEquals("ENDED", series.get(shopId, created.id()).status().name());
        assertEquals(4, scheduledCount(created.id()));
        assertTrue(reservations.reservations(barberId, startDate.plusWeeks(5), startDate.plusWeeks(6), null).isEmpty());
    }

    private long scheduledCount(UUID seriesId) {
        return appointments.findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                seriesId, startDate.atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).count();
    }

    private com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesResponse createWeeklySeries(
            LocalDate from, LocalDate to) {
        return series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), from, to, List.of()));
    }

    private com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesResponse createWeeklySeriesAt(
            LocalDate from, LocalDate to, LocalTime time) {
        return series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                time, from, to, List.of()));
    }

    private void insertAppointmentForFixedSeries(UUID seriesId, LocalDate originalDate,
                                                 LocalDateTime appointmentDateTime) {
        UUID appointmentId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO appointments
                    (id, customer_id, barber_id, total_price, appointment_date_time, status, notes,
                     created_at, cancel_token, reserved_duration_minutes, fixed_appointment_series_id,
                     fixed_original_occurrence_date)
                VALUES (?, ?, ?, 50.00, ?, 'SCHEDULED', NULL, CURRENT_TIMESTAMP, ?, 30, ?, ?)
                """, appointmentId, customerId, barberId, appointmentDateTime, UUID.randomUUID().toString(),
                seriesId, originalDate);
        jdbc.update("INSERT INTO appointment_services(appointment_id, service_id) VALUES (?, ?)",
                appointmentId, serviceId);
    }

    private void addManualSlot(DayOfWeek day, LocalTime time) {
        UUID weeklyId = jdbc.queryForObject("SELECT ws.id FROM weekly_schedule ws "
                + "JOIN barber_schedules bs ON bs.id = ws.barber_schedule_id "
                + "WHERE bs.barber_id = ? AND ws.day_of_week = ?", UUID.class, barberId, day.name());
        jdbc.update("INSERT INTO weekly_schedule_slots(weekly_schedule_id, slot_time) VALUES (?, ?)", weeklyId, time);
    }

    private UUID seriesIdFor(LocalDate originalDate) {
        return appointments.findByBarberIdAndAppointmentDateTimeBetween(barberId,
                originalDate.atStartOfDay(), originalDate.plusDays(1).atStartOfDay()).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED)
                .map(com.barbersaas.appointments.entity.AppointmentEntity::getFixedAppointmentSeriesId)
                .filter(java.util.Objects::nonNull).findFirst().orElseThrow();
    }

    private LocalDate secondFridayOnOrAfter(LocalDate date) {
        YearMonth month = YearMonth.from(date);
        while (true) {
            LocalDate candidate = month.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(2, DayOfWeek.FRIDAY));
            if (!candidate.isBefore(date)) return candidate;
            month = month.plusMonths(1);
        }
    }

    @Test
    void resumingSeriesRevalidatesAnOverrideAgainstAnotherActiveSeries() {
        LocalDate originalDate = startDate.plusWeeks(6);
        LocalDate replacementDate = originalDate.plusDays(1);
        var created = series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.MONDAY, null,
                LocalTime.of(11, 0), originalDate, originalDate.plusWeeks(2), List.of()));
        series.overrideOccurrence(shopId, created.id(), originalDate,
                new FixedAppointmentOverrideRequest(replacementDate.atTime(11, 0)));

        series.pause(shopId, created.id(), new FixedAppointmentActionRequest(originalDate));
        series.create(shopId, new FixedAppointmentSeriesRequest(
                barberId, "Fixture customer", "11987654322", List.of(serviceId),
                FixedAppointmentRecurrence.WEEKLY, DayOfWeek.TUESDAY, null,
                LocalTime.of(11, 0), replacementDate, replacementDate.plusWeeks(2), List.of()));

        assertThrows(BusinessException.class, () -> series.resume(shopId, created.id(),
                new FixedAppointmentActionRequest(originalDate)));
    }
}
