package com.barbersaas.scheduleextras;

import com.barbersaas.appointments.dto.CreateAppointmentRequest;
import com.barbersaas.appointments.dto.UpdateAppointmentRequest;
import com.barbersaas.appointments.service.AppointmentService;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.fixedappointments.service.FixedAppointmentSeriesService;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesRequest;
import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.appointments.dto.DailyAgendaResponse;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.exception.NotFoundException;
import com.barbersaas.scheduleblock.dto.CreateScheduleBlockRequest;
import com.barbersaas.scheduleblock.dto.UpdateScheduleBlockRequest;
import com.barbersaas.scheduleblock.service.ScheduleBlockService;
import com.barbersaas.scheduleextras.dto.ScheduleExtraSlotRequest;
import com.barbersaas.scheduleextras.service.ScheduleExtraSlotService;
import com.barbersaas.weeklyschedule.dto.WeeklyScheduleDayDto;
import com.barbersaas.weeklyschedule.dto.WeeklyScheduleRequest;
import com.barbersaas.weeklyschedule.service.WeeklyScheduleService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("local")
@AutoConfigureMockMvc
class ScheduleDateAdjustmentsIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc http;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @Autowired AppointmentService appointments;
    @Autowired AppointmentRepository appointmentRepository;
    @Autowired FixedAppointmentSeriesService fixedSeries;
    @Autowired ScheduleExtraSlotService extras;
    @Autowired ScheduleBlockService blocks;
    @Autowired WeeklyScheduleService weekly;
    @Autowired com.barbersaas.availabilityinterest.service.AvailabilityInterestService interests;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    UUID shop, barber, customer, service, secondService, schedule;
    LocalDate date;

    @BeforeEach void setup() {
        shop = UUID.randomUUID(); barber = UUID.randomUUID(); customer = UUID.randomUUID();
        service = UUID.randomUUID(); secondService = UUID.randomUUID(); schedule = UUID.randomUUID();
        date = LocalDate.now().plusDays(2);
        while (date.getDayOfWeek() != DayOfWeek.WEDNESDAY) date = date.plusDays(1);
        jdbc.update("INSERT INTO barbershops VALUES (?, 'Schedule fixture', true)", shop);
        jdbc.update("INSERT INTO barbers (id,name,email,phone,active,barbershop_id) VALUES (?, 'Barber fixture', ?, 'test', true, ?)",
                barber, barber + "@example.test", shop);
        jdbc.update("INSERT INTO customers (id,name,phone,active,barbershop_id) VALUES (?, 'Customer fixture', '11987654322', true, ?)", customer, shop);
        jdbc.update("INSERT INTO services (id,name,duration_minutes,price,active,barbershop_id) VALUES (?, 'Service fixture', 30, 40, true, ?)", service, shop);
        jdbc.update("INSERT INTO services (id,name,duration_minutes,price,active,barbershop_id) VALUES (?, 'Second service fixture', 90, 15, true, ?)", secondService, shop);
        jdbc.update("INSERT INTO barber_schedules VALUES (?, ?, 30, 0)", schedule, barber);
        for (var day : DayOfWeek.values()) {
            int duration = day == DayOfWeek.MONDAY ? 40 : 30;
            UUID weeklyId = UUID.randomUUID();
            jdbc.update("INSERT INTO weekly_schedule (id,barber_schedule_id,day_of_week,start_time,end_time,working_day,configuration_mode,default_duration_minutes) VALUES (?, ?, ?, '09:00', '19:30', true,'MANUAL',?)",
                    weeklyId, schedule, day.name(), duration);
            for (int minute = 9 * 60; minute <= 19 * 60 + 30; minute += duration) {
                jdbc.update("INSERT INTO weekly_schedule_slots (id,weekly_schedule_id,slot_time) VALUES (?, ?, ?)",
                        UUID.randomUUID(), weeklyId, LocalTime.of(minute / 60, minute % 60));
            }
        }
    }
    @AfterEach void cleanup() {
        if (shop == null) return;
        jdbc.update("DELETE FROM appointment_services WHERE service_id IN (?, ?)", service, secondService);
        jdbc.update("DELETE FROM availability_interests WHERE customer_id = ?", customer);
        jdbc.update("DELETE FROM fixed_appointment_occurrence_exceptions WHERE series_id IN "
                + "(SELECT id FROM fixed_appointment_series WHERE barber_id = ?)", barber);
        jdbc.update("DELETE FROM appointments WHERE barber_id = ?", barber);
        jdbc.update("DELETE FROM fixed_appointment_series WHERE barber_id = ?", barber);
        jdbc.update("DELETE FROM available_slots WHERE barber_id = ?", barber);
        jdbc.update("DELETE FROM schedule_extra_slots WHERE barber_schedule_id = ?", schedule);
        jdbc.update("DELETE FROM schedule_blocks WHERE barber_schedule_id = ?", schedule);
        jdbc.update("DELETE FROM weekly_schedule WHERE barber_schedule_id = ?", schedule);
        jdbc.update("DELETE FROM barber_schedules WHERE id = ?", schedule);
        jdbc.update("DELETE FROM services WHERE id IN (?, ?)", service, secondService);
        jdbc.update("DELETE FROM customers WHERE barbershop_id = ?", shop);
        jdbc.update("DELETE FROM barbers WHERE id = ?", barber);
        jdbc.update("DELETE FROM barbershops WHERE id = ?", shop);
    }
    @Test void extrasInsideBeforeAndAfterHoursAreDateScopedAndCanBeUndone() {
        for (var time : List.of(LocalTime.of(8,30), LocalTime.of(12,15), LocalTime.of(20,0))) {
            var extra = extras.create(barber, new ScheduleExtraSlotRequest(date.atTime(time)));
            assertTrue(appointments.getAvailableSlots(barber, date).contains(time));
            assertFalse(appointments.getAvailableSlots(barber, date.plusWeeks(1)).contains(time));
            var row = appointments.getDailyAgenda(barber, date).getSlots().stream()
                    .filter(s -> s.getDateTime().toLocalTime().equals(time)).findFirst().orElseThrow();
            assertEquals(extra.id(), row.getExtraSlotId());
            assertEquals("EXTRA", row.getSource());
            assertEquals(30, row.getDurationMinutes());
            assertThrows(BusinessException.class, () -> extras.create(barber, new ScheduleExtraSlotRequest(date.atTime(time))));
            assertThrows(NotFoundException.class, () -> extras.delete(UUID.fromString("3700633c-35f1-4ab9-af18-c60f8eb23b45"), extra.id()));
            extras.delete(barber, extra.id());
            assertFalse(appointments.getAvailableSlots(barber, date).contains(time));
        }
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM available_slots WHERE barber_id = ?", Integer.class, barber));
    }
    @Test void midnightExtraIsFilteredByNextDayAppointment() {
        var late = date.atTime(23,50);
        extras.create(barber,new ScheduleExtraSlotRequest(late));
        extras.create(barber,new ScheduleExtraSlotRequest(late.plusMinutes(20)));
        appointments.create(barber,request(late.plusMinutes(20)));
        assertFalse(appointments.getAvailableSlots(barber,date).contains(late.toLocalTime()));
        assertEquals("BLOCKED", appointments.getDailyAgenda(barber,date).getSlots().stream()
                .filter(s -> s.getDateTime().equals(late)).findFirst().orElseThrow().getStatus().name());
    }
    @Test void longAppointmentFromPreviousDateIsIncludedInAvailabilityChecks() {
        createLongPreviousDateAppointment();

        assertFalse(appointments.getAvailableSlots(barber, date).contains(LocalTime.of(9, 30)));
        assertTrue(appointments.getAvailableSlots(barber, date).contains(LocalTime.of(10, 0)));
    }
    @Test void newExtraCannotOverlapLongAppointmentStartedOnPreviousDate() {
        createLongPreviousDateAppointment();

        assertThrows(BusinessException.class,
                () -> extras.create(barber, new ScheduleExtraSlotRequest(date.atTime(9, 0))));
    }
    @Test void midnightExtraIsFilteredByNextDayBlock() {
        var late = date.atTime(23,50);
        extras.create(barber,new ScheduleExtraSlotRequest(late));
        blocks.create(barber,new CreateScheduleBlockRequest(late.plusMinutes(10),late.plusMinutes(25),null));
        assertFalse(appointments.getAvailableSlots(barber,date).contains(late.toLocalTime()));
    }
    @Test void extraOnClosedWeeklyDayDoesNotChangeRecurringSchedule() {
        jdbc.update("UPDATE weekly_schedule SET working_day=false,start_time=null,end_time=null WHERE barber_schedule_id=? AND day_of_week='WEDNESDAY'", schedule);
        assertTrue(appointments.getAvailableSlots(barber,date).isEmpty());
        extras.create(barber, new ScheduleExtraSlotRequest(date.atTime(20,0)));
        assertEquals(List.of(LocalTime.of(20,0)), appointments.getAvailableSlots(barber,date));
        assertTrue(appointments.getDailyAgenda(barber,date).isWorkingDay());
        assertTrue(appointments.getAvailableSlots(barber,date.plusWeeks(1)).isEmpty());
    }
    @Test void extrasCanBeBookedAndOccupiedAppointmentsArePreserved() {
        var time = date.atTime(20,0);
        var extra = extras.create(barber,new ScheduleExtraSlotRequest(time));
        var appointment = appointments.create(barber,request(time));
        assertFalse(appointments.getAvailableSlots(barber,date).contains(time.toLocalTime()));
        assertThrows(BusinessException.class, () -> extras.delete(barber,extra.id()));
        assertThrows(BusinessException.class, () -> extras.create(barber,new ScheduleExtraSlotRequest(time.plusMinutes(10))));
        assertThrows(BusinessException.class, () -> blocks.create(barber,new CreateScheduleBlockRequest(time,time.plusMinutes(30),null)));
        assertEquals("SCHEDULED", jdbc.queryForObject("SELECT status FROM appointments WHERE id=?",String.class,appointment.getId()));
        assertEquals(time,jdbc.queryForObject("SELECT appointment_date_time FROM appointments WHERE id=?",LocalDateTime.class,appointment.getId()));
    }
    @Test void durationChangesDoNotRewriteAppointmentOrExtraSnapshots() {
        var dateExtra = extras.create(barber, new ScheduleExtraSlotRequest(date.atTime(20,0)));
        var oldAppointment = appointments.create(barber, request(date.atTime(10,0)));
        assertEquals(30, jdbc.queryForObject("SELECT reserved_duration_minutes FROM appointments WHERE id=?", Integer.class, oldAppointment.getId()));

        jdbc.update("UPDATE weekly_schedule SET default_duration_minutes=45 WHERE barber_schedule_id=? AND day_of_week='WEDNESDAY'", schedule);
        assertEquals(30, jdbc.queryForObject("SELECT duration_minutes FROM schedule_extra_slots WHERE id=?", Integer.class, dateExtra.id()));
        assertEquals(30, jdbc.queryForObject("SELECT reserved_duration_minutes FROM appointments WHERE id=?", Integer.class, oldAppointment.getId()));

        var newAppointment = appointments.create(barber, request(date.atTime(11,0)));
        var extraAppointment = appointments.create(barber, request(date.atTime(20,0)));
        assertEquals(45, jdbc.queryForObject("SELECT reserved_duration_minutes FROM appointments WHERE id=?", Integer.class, newAppointment.getId()));
        assertEquals(30, jdbc.queryForObject("SELECT reserved_duration_minutes FROM appointments WHERE id=?", Integer.class, extraAppointment.getId()));
    }

    @Test void serviceOnlyAppointmentEditPreservesDurationSnapshotButRescheduleUsesDestinationDuration() {
        var originalTime = date.atTime(10, 0);
        var appointment = appointments.create(barber, request(originalTime));
        appointments.create(barber, request(originalTime.plusMinutes(30)));
        var days = currentWeeklyDays();
        day(days, DayOfWeek.WEDNESDAY).setDefaultDurationMinutes(45);
        weekly.updateWeeklySchedule(barber, new WeeklyScheduleRequest(days));

        appointments.update(barber, appointment.getId(), new UpdateAppointmentRequest(
                customer, List.of(service, secondService), originalTime, null));
        assertEquals(30, jdbc.queryForObject("SELECT reserved_duration_minutes FROM appointments WHERE id=?", Integer.class, appointment.getId()));

        appointments.update(barber, appointment.getId(), new UpdateAppointmentRequest(
                customer, List.of(service, secondService), originalTime.plusHours(1), null));
        assertEquals(45, jdbc.queryForObject("SELECT reserved_duration_minutes FROM appointments WHERE id=?", Integer.class, appointment.getId()));
    }

    @Test void overlappingManualStartsAreAlternativesAndCannotBothBeBooked() {
        var days = currentWeeklyDays();
        var wednesday = day(days, DayOfWeek.WEDNESDAY);
        wednesday.setConfigurationMode(com.barbersaas.weeklyschedule.enums.WeeklyScheduleMode.MANUAL);
        wednesday.setDefaultDurationMinutes(30);
        wednesday.setSlots(List.of(LocalTime.of(9, 0), LocalTime.of(9, 15)));
        weekly.updateWeeklySchedule(barber, new WeeklyScheduleRequest(days));

        assertTrue(appointments.getAvailableSlots(barber, date).containsAll(
                List.of(LocalTime.of(9, 0), LocalTime.of(9, 15))));
        var first = appointments.create(barber, request(date.atTime(9, 0)));

        assertFalse(appointments.getAvailableSlots(barber, date).contains(LocalTime.of(9, 15)));
        assertThrows(BusinessException.class,
                () -> appointments.create(barber, request(date.atTime(9, 15))));
        assertEquals(date.atTime(9, 0), jdbc.queryForObject(
                "SELECT appointment_date_time FROM appointments WHERE id=?", LocalDateTime.class, first.getId()));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM appointments WHERE barber_id=? AND status='SCHEDULED'", Integer.class, barber));
    }

    @Test void copyingDayPreservesTargetClosedStateAndRollsBackAllTargetsIfOccupiedStartWouldBeRemoved() {
        var days = currentWeeklyDays();
        var tuesday = day(days, DayOfWeek.TUESDAY);
        tuesday.setWorkingDay(false);
        weekly.updateWeeklySchedule(barber, new WeeklyScheduleRequest(days));

        var monday = day(currentWeeklyDays(), DayOfWeek.MONDAY);
        weekly.copyDay(barber, DayOfWeek.MONDAY, List.of(DayOfWeek.TUESDAY));
        var copiedTuesday = day(weekly.getWeeklySchedule(barber).getWeeklySchedule(), DayOfWeek.TUESDAY);
        assertFalse(copiedTuesday.isWorkingDay());
        assertEquals(monday.getConfigurationMode(), copiedTuesday.getConfigurationMode());
        assertEquals(monday.getDefaultDurationMinutes(), copiedTuesday.getDefaultDurationMinutes());
        assertEquals(monday.getSlots(), copiedTuesday.getSlots());

        var thursdayAppointment = appointments.create(barber, request(date.plusDays(1).atTime(9, 30)));
        var tuesdayBeforeFailedCopy = day(currentWeeklyDays(), DayOfWeek.TUESDAY);
        var thursdayBeforeFailedCopy = day(currentWeeklyDays(), DayOfWeek.THURSDAY);

        assertThrows(BusinessException.class, () -> weekly.copyDay(barber, DayOfWeek.MONDAY,
                List.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY)));

        var afterFailedCopy = currentWeeklyDays();
        var tuesdayAfter = day(afterFailedCopy, DayOfWeek.TUESDAY);
        var thursdayAfter = day(afterFailedCopy, DayOfWeek.THURSDAY);
        assertEquals(tuesdayBeforeFailedCopy.getConfigurationMode(), tuesdayAfter.getConfigurationMode());
        assertEquals(tuesdayBeforeFailedCopy.getDefaultDurationMinutes(), tuesdayAfter.getDefaultDurationMinutes());
        assertEquals(tuesdayBeforeFailedCopy.getSlots(), tuesdayAfter.getSlots());
        assertEquals(thursdayBeforeFailedCopy.getConfigurationMode(), thursdayAfter.getConfigurationMode());
        assertEquals(thursdayBeforeFailedCopy.getDefaultDurationMinutes(), thursdayAfter.getDefaultDurationMinutes());
        assertEquals(thursdayBeforeFailedCopy.getSlots(), thursdayAfter.getSlots());
        assertEquals("SCHEDULED", jdbc.queryForObject("SELECT status FROM appointments WHERE id=?", String.class, thursdayAppointment.getId()));
        assertEquals(date.plusDays(1).atTime(9, 30), jdbc.queryForObject(
                "SELECT appointment_date_time FROM appointments WHERE id=?", LocalDateTime.class, thursdayAppointment.getId()));
    }

    @Test void weeklyEditCannotRemoveAConfirmedAppointmentStart() {
        var appointment = appointments.create(barber, request(date.atTime(10, 0)));
        var days = currentWeeklyDays();
        var wednesday = day(days, DayOfWeek.WEDNESDAY);
        wednesday.setSlots(List.of(LocalTime.of(9, 0), LocalTime.of(9, 15)));

        assertThrows(BusinessException.class,
                () -> weekly.updateWeeklySchedule(barber, new WeeklyScheduleRequest(days)));

        var persistedWednesday = day(currentWeeklyDays(), DayOfWeek.WEDNESDAY);
        assertTrue(persistedWednesday.getSlots().contains(LocalTime.of(10, 0)));
        assertEquals("SCHEDULED", jdbc.queryForObject("SELECT status FROM appointments WHERE id=?", String.class, appointment.getId()));
        assertEquals(date.atTime(10, 0), jdbc.queryForObject(
                "SELECT appointment_date_time FROM appointments WHERE id=?", LocalDateTime.class, appointment.getId()));
        assertEquals(30, jdbc.queryForObject("SELECT reserved_duration_minutes FROM appointments WHERE id=?", Integer.class, appointment.getId()));
    }

    @Test void closingAndRevertingDateLeavesAppointmentsAndGeneralBlocksIntact() {
        var scheduled = appointments.create(barber, request(date.atTime(10,0)));
        var general = blocks.create(barber, new CreateScheduleBlockRequest(date.atTime(15,0), date.atTime(16,0), "Férias"));

        var close = blocks.closeDay(barber, date);
        assertEquals("SCHEDULED", jdbc.queryForObject("SELECT status FROM appointments WHERE id=?", String.class, scheduled.getId()));
        assertEquals(date.atTime(10,0), jdbc.queryForObject("SELECT appointment_date_time FROM appointments WHERE id=?", LocalDateTime.class, scheduled.getId()));
        assertTrue(appointments.getAvailableSlots(barber, date).isEmpty());
        assertTrue(appointments.getDailyAgenda(barber, date).getSlots().stream().anyMatch(s -> scheduled.getId().equals(s.getAppointmentId())));

        var preview = blocks.previewDateAdjustments(barber, date);
        assertEquals(1, preview.scheduledAppointmentCount());
        assertEquals(List.of(close.getId()), preview.removableDateBlocks().stream().map(com.barbersaas.scheduleblock.dto.DateAdjustmentItem::id).toList());
        assertTrue(preview.preservedBlocks().stream().anyMatch(item -> general.getId().equals(item.id())));
        blocks.revertDateAdjustments(barber, date, new com.barbersaas.scheduleblock.dto.RevertDateAdjustmentsRequest(
                List.of(), preview.removableDateBlocks().stream().map(com.barbersaas.scheduleblock.dto.DateAdjustmentItem::id).toList()));

        assertEquals("SCHEDULED", jdbc.queryForObject("SELECT status FROM appointments WHERE id=?", String.class, scheduled.getId()));
        assertTrue(appointments.getAvailableSlots(barber, date).contains(LocalTime.of(11,0)));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM schedule_blocks WHERE id=?", Integer.class, general.getId()));
    }

    @Test void staleDateAdjustmentPreviewDoesNotDeleteNewAdjustments() {
        extras.create(barber, new ScheduleExtraSlotRequest(date.atTime(20, 0)));
        var preview = blocks.previewDateAdjustments(barber, date);
        extras.create(barber, new ScheduleExtraSlotRequest(date.atTime(20, 30)));

        assertThrows(BusinessException.class, () -> blocks.revertDateAdjustments(barber, date,
                new com.barbersaas.scheduleblock.dto.RevertDateAdjustmentsRequest(
                        preview.removableExtras().stream().map(com.barbersaas.scheduleblock.dto.DateAdjustmentItem::id).toList(),
                        preview.removableDateBlocks().stream().map(com.barbersaas.scheduleblock.dto.DateAdjustmentItem::id).toList())));

        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM schedule_extra_slots WHERE barber_schedule_id=?", Integer.class, schedule));
    }
    @Test void overlapBlocksWorkForThirtyAndFortyMinutesIncludingWholeDayAndCrossDay() {
        for (var day : List.of(date,date.minusDays(2))) {
            int duration=day.getDayOfWeek()==DayOfWeek.MONDAY?40:30;
            for (var range : List.of(
                    new LocalDateTime[]{day.atTime(13,0),day.atTime(15,0)},
                    new LocalDateTime[]{day.atTime(9,10),day.atTime(9,20)},
                    new LocalDateTime[]{day.atTime(9,0),day.atTime(9,0).plusMinutes(duration)},
                    new LocalDateTime[]{day.minusDays(1).atTime(23,0),day.atTime(10,10)},
                    new LocalDateTime[]{day.atStartOfDay(),day.plusDays(1).atStartOfDay()})) {
                var original=appointments.getAvailableSlots(barber,day);
                var block=blocks.create(barber,new CreateScheduleBlockRequest(range[0],range[1],null));
                var expected=original.stream().filter(t -> !day.atTime(t).isBefore(range[1])
                        || !day.atTime(t).plusMinutes(duration).isAfter(range[0])).toList();
                assertEquals(expected,appointments.getAvailableSlots(barber,day));
                blocks.delete(barber,block.getId());
                assertEquals(original,appointments.getAvailableSlots(barber,day));
            }
        }
    }
    @Test void extraBlockedOrOccupiedIsFilteredAndInvalidAdjustmentsAreRejected() {
        var time=date.atTime(20,0);
        var extra=extras.create(barber,new ScheduleExtraSlotRequest(time));
        var block=blocks.create(barber,new CreateScheduleBlockRequest(time.plusMinutes(10),time.plusMinutes(20),null));
        assertFalse(appointments.getAvailableSlots(barber,date).contains(time.toLocalTime()));
        assertThrows(BusinessException.class,()->appointments.create(barber,request(time)));
        blocks.delete(barber,block.getId());
        assertTrue(appointments.getAvailableSlots(barber,date).contains(time.toLocalTime()));
        extras.delete(barber,extra.id());
        block=blocks.create(barber,new CreateScheduleBlockRequest(time,time.plusMinutes(30),null));
        assertThrows(BusinessException.class,()->extras.create(barber,new ScheduleExtraSlotRequest(time)));
        var id=block.getId();
        assertThrows(BusinessException.class,()->blocks.update(barber,id,new UpdateScheduleBlockRequest(time,time.minusMinutes(1),null)));
        assertThrows(BusinessException.class,()->blocks.create(barber,new CreateScheduleBlockRequest(time,time,null)));
        assertThrows(BusinessException.class,()->extras.create(barber,new ScheduleExtraSlotRequest(time.withSecond(1))));
        assertThrows(BusinessException.class,()->extras.create(barber,new ScheduleExtraSlotRequest(LocalDateTime.now().minusDays(1))));
        assertThrows(BusinessException.class,()->extras.create(barber,new ScheduleExtraSlotRequest(time.plusDays(31))));
        assertThrows(BusinessException.class,()->extras.create(barber,new ScheduleExtraSlotRequest(date.atTime(9,0))));
    }
    @Test void canceledAppointmentDoesNotOccupyExtraAndOccupiedStandardCannotBeBlocked() {
        var time=date.atTime(9,0);
        var a=appointments.create(barber,request(time));
        assertThrows(BusinessException.class,()->blocks.create(barber,new CreateScheduleBlockRequest(time,time.plusMinutes(30),null)));
        jdbc.update("UPDATE appointments SET status='CANCELED' WHERE id=?",a.getId());
        assertTrue(appointments.getAvailableSlots(barber,date).contains(time.toLocalTime()));
        var block=blocks.create(barber,new CreateScheduleBlockRequest(time,time.plusMinutes(30),null));
        assertFalse(appointments.getAvailableSlots(barber,date).contains(time.toLocalTime()));
        blocks.delete(barber,block.getId());
        assertTrue(appointments.getAvailableSlots(barber,date).contains(time.toLocalTime()));
    }
    @Test void concurrentDuplicateExtraIsControlledByLockAndUniqueConstraint() throws Exception {
        var time=date.atTime(20,0);
        var results=concurrent(() -> extras.create(barber,new ScheduleExtraSlotRequest(time)),
                () -> extras.create(barber,new ScheduleExtraSlotRequest(time)));
        assertEquals(1,results.stream().filter(Boolean::booleanValue).count());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM schedule_extra_slots WHERE barber_schedule_id=?",Integer.class,schedule));
    }
    @Test void concurrentOverlappingReservationsCannotBothSucceed() throws Exception {
        var time=date.atTime(20,0);
        extras.create(barber,new ScheduleExtraSlotRequest(time));
        extras.create(barber,new ScheduleExtraSlotRequest(time.plusMinutes(10)));
        var results=concurrent(() -> appointments.create(barber,request(time)),
                () -> appointments.create(barber,request(time.plusMinutes(10))));
        assertEquals(1,results.stream().filter(Boolean::booleanValue).count());
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM appointments WHERE barber_id=? AND status='SCHEDULED'",Integer.class,barber));
    }
    @Test void concurrentAdminUpdateAndAnticipationAcceptanceDoNotDeadlock() throws Exception {
        var a = appointments.create(barber,request(date.plusDays(2).atTime(10,0)));
        var interestRequest = new com.barbersaas.availabilityinterest.dto.CreateAvailabilityInterestRequest();
        interestRequest.setAppointmentId(a.getId());
        var interest = new org.springframework.transaction.support.TransactionTemplate(transactions)
                .execute(status -> interests.create(customer,interestRequest));
        UUID slot = UUID.randomUUID();
        jdbc.update("INSERT INTO available_slots (id,barber_id,available_date_time,status,created_at) VALUES (?,?,?,'AVAILABLE',now()+interval '1 second')",slot,barber,date.atTime(10,0));
        var accept = new com.barbersaas.availabilityinterest.dto.AcceptAvailabilityInterestRequest();
        accept.setAvailableSlotId(slot);
        var results=concurrent(() -> appointments.update(barber,a.getId(),
                        new com.barbersaas.appointments.dto.UpdateAppointmentRequest(customer,List.of(service),date.plusDays(1).atTime(10,0),null)),
                () -> interests.accept(customer,interest.getId(),accept));
        assertTrue(results.stream().anyMatch(Boolean::booleanValue));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM appointments WHERE barber_id=? AND status='SCHEDULED'",Integer.class,barber));
    }
    @Test void concurrentBlockAndReservationPreserveOneValidState() throws Exception {
        var time=date.atTime(10,0);
        var results=concurrent(() -> appointments.create(barber,request(time)),
                () -> blocks.create(barber,new CreateScheduleBlockRequest(time,time.plusMinutes(30),null)));
        assertEquals(1,results.stream().filter(Boolean::booleanValue).count());
        assertEquals(1,jdbc.queryForObject("SELECT (SELECT count(*) FROM appointments WHERE barber_id=?) + (SELECT count(*) FROM schedule_blocks WHERE barber_schedule_id=?)",Integer.class,barber,schedule));
    }
    @Test void concurrentPublicBookingAdminGridEditAndFixedReservationSerialize() throws Exception {
        var time = date.atTime(10, 0);
        var editedDays = currentWeeklyDays();
        day(editedDays, date.getDayOfWeek()).setEndTime(LocalTime.of(20, 0));
        var fixedRequest = new FixedAppointmentSeriesRequest(barber, "Fixed customer fixture", "11987654323",
                List.of(service), FixedAppointmentRecurrence.WEEKLY, date.getDayOfWeek(), null,
                time.toLocalTime(), date, date, List.of());

        var outcomes = concurrent(
                () -> appointments.create(barber, request(time)),
                () -> fixedSeries.create(shop, fixedRequest),
                () -> weekly.updateWeeklySchedule(barber, new WeeklyScheduleRequest(editedDays)));

        assertTrue(outcomes.get(2), "the unrelated weekly grid update should be preserved");
        assertEquals(1, outcomes.subList(0, 2).stream().filter(Boolean::booleanValue).count(),
                "exactly one of the public appointment and fixed occurrence may reserve the same start");
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM appointments WHERE barber_id=? "
                + "AND appointment_date_time=? AND status='SCHEDULED'", Integer.class, barber, time));
        assertFalse(appointments.getAvailableSlots(barber, date).contains(time.toLocalTime()));
        var agenda = appointments.getDailyAgenda(barber, date).getSlots().stream()
                .filter(slot -> slot.getDateTime().equals(time)).findFirst().orElseThrow();
        assertEquals("OCCUPIED", agenda.getStatus().name());
    }
    @Test void weeklyTimeRangeChangeDoesNotRewriteManualSlotsOrDateExtras() {
        var extra = extras.create(barber, new ScheduleExtraSlotRequest(date.atTime(20,0)));
        jdbc.update("UPDATE weekly_schedule SET end_time='20:00' WHERE barber_schedule_id=? AND day_of_week='WEDNESDAY'",schedule);
        var row=appointments.getDailyAgenda(barber,date).getSlots().stream()
                .filter(r->r.getDateTime().equals(date.atTime(20,0))).findFirst().orElseThrow();
        assertEquals("EXTRA",row.getSource());
        assertEquals(30, row.getDurationMinutes());
        extras.delete(barber,extra.id());
        assertFalse(appointments.getAvailableSlots(barber,date).contains(LocalTime.of(20,0)));
    }
    @Test void adminAndPublicHttpFlowHonorsDataDateAndTenantBoundaries() throws Exception {
        UUID admin=UUID.randomUUID();
        String email=admin+"@example.test";
        jdbc.update("INSERT INTO admin_users (id,barbershop_id,name,email,password_hash,active,created_at) VALUES (?,?,'Fixture',?,?,true,now())",admin,shop,email,passwords.encode("fixture-test-password"));
        try {
            String login=http.perform(post("/api/auth/login").contentType("application/json")
                    .content(json.writeValueAsString(Map.of("email",email,"password","fixture-test-password"))))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            String auth="Bearer "+json.readTree(login).get("token").asText();
            String route="/api/v1/barbers/"+barber;
            LocalTime fixedTime = LocalTime.of(9, 30);
            var fixed = fixedSeries.create(shop, new FixedAppointmentSeriesRequest(barber,
                    "Fixed HTTP fixture", "11987654324", List.of(service), FixedAppointmentRecurrence.WEEKLY,
                    date.getDayOfWeek(), null, fixedTime, date, date, List.of()));
            http.perform(get("/api/public/barbers/"+barber+"/available-slots").param("date",date.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$",org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("09:30:00"))));
            String agendaJson = http.perform(get(route+"/daily-agenda").param("date",date.toString())
                            .header("Authorization",auth))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            DailyAgendaResponse adminAgenda = json.readValue(agendaJson, DailyAgendaResponse.class);
            var fixedAgendaSlot = adminAgenda.getSlots().stream()
                    .filter(slot -> slot.getDateTime().equals(date.atTime(fixedTime))).findFirst().orElseThrow();
            assertEquals("OCCUPIED", fixedAgendaSlot.getStatus().name());
            assertTrue(fixedAgendaSlot.isFixedAppointment());
            assertEquals(fixed.id(), appointmentRepository.findById(fixedAgendaSlot.getAppointmentId()).orElseThrow()
                    .getFixedAppointmentSeriesId());
            http.perform(post(route+"/schedule-blocks").header("Authorization",auth).contentType("application/json")
                    .content(json.writeValueAsString(Map.of("startDateTime",date.atTime(13,0).toString(),"endDateTime",date.atTime(15,0).toString()))))
                    .andExpect(status().isCreated());
            http.perform(get("/api/public/barbers/"+barber+"/available-slots").param("date",date.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$",org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("14:00:00"))));
            String result=http.perform(post(route+"/schedule-extra-slots").header("Authorization",auth).contentType("application/json")
                    .content("{\"dateTime\":\""+date.atTime(20,0)+"\"}"))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            String id=json.readTree(result).get("id").asText();
            http.perform(get("/api/public/barbers/"+barber+"/available-slots").param("date",date.toString()))
                    .andExpect(jsonPath("$",org.hamcrest.Matchers.hasItem("20:00:00")));
            http.perform(get("/api/public/barbers/"+barber+"/available-slots").param("date",date.plusWeeks(1).toString()))
                    .andExpect(jsonPath("$",org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("20:00:00"))));
            http.perform(get("/api/v1/barbers/3700633c-35f1-4ab9-af18-c60f8eb23b45/schedule-extra-slots").param("date",date.toString()).header("Authorization",auth))
                    .andExpect(status().isForbidden());
            http.perform(delete(route+"/schedule-extra-slots/"+id).header("Authorization",auth)).andExpect(status().isNoContent());
            http.perform(get("/api/public/barbers/"+barber+"/available-slots").param("date",date.toString()))
                    .andExpect(jsonPath("$",org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("20:00:00"))));
            http.perform(post(route+"/schedule-blocks").header("Authorization",auth).contentType("application/json")
                    .content(json.writeValueAsString(Map.of("startDateTime",date.atTime(15,0).toString(),"endDateTime",date.atTime(13,0).toString()))))
                    .andExpect(status().isBadRequest());
        } finally {
            jdbc.update("DELETE FROM admin_sessions WHERE admin_user_id=?",admin);
            jdbc.update("DELETE FROM admin_users WHERE id=?",admin);
        }
    }

    @Test void databaseUniqueConstraintIsTheFinalDuplicateProtection() {
        var time=date.atTime(20,0);
        extras.create(barber,new ScheduleExtraSlotRequest(time));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update(
                "INSERT INTO schedule_extra_slots VALUES (?,?,?,now())",UUID.randomUUID(),schedule,time));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM schedule_extra_slots WHERE barber_schedule_id=?",Integer.class,schedule));
    }

    private CreateAppointmentRequest request(LocalDateTime time) {
        var request=new CreateAppointmentRequest(); request.setCustomerId(customer);
        request.setServiceIds(List.of(service)); request.setAppointmentDateTime(time); return request;
    }
    private List<WeeklyScheduleDayDto> currentWeeklyDays() {
        return weekly.getWeeklySchedule(barber).getWeeklySchedule().stream().map(source -> {
            var dto = new WeeklyScheduleDayDto();
            dto.setDayOfWeek(source.getDayOfWeek());
            dto.setWorkingDay(source.isWorkingDay());
            dto.setStartTime(source.getStartTime());
            dto.setEndTime(source.getEndTime());
            dto.setBreakStartTime(source.getBreakStartTime());
            dto.setBreakEndTime(source.getBreakEndTime());
            dto.setConfigurationMode(source.getConfigurationMode());
            dto.setDefaultDurationMinutes(source.getDefaultDurationMinutes());
            dto.setSlots(source.getSlots());
            return dto;
        }).toList();
    }
    private void createLongPreviousDateAppointment() {
        var days = currentWeeklyDays();
        var previousWeekday = day(days, date.minusDays(1).getDayOfWeek());
        previousWeekday.setDefaultDurationMinutes(660);
        previousWeekday.setSlots(List.of(LocalTime.of(9, 0)));
        day(days, date.getDayOfWeek()).setSlots(List.of(LocalTime.of(9, 30), LocalTime.of(10, 0)));
        weekly.updateWeeklySchedule(barber, new WeeklyScheduleRequest(days));

        var start = date.minusDays(1).atTime(23, 0);
        extras.create(barber, new ScheduleExtraSlotRequest(start));
        appointments.create(barber, request(start));
    }
    private WeeklyScheduleDayDto day(List<WeeklyScheduleDayDto> days, DayOfWeek day) {
        return days.stream().filter(dto -> dto.getDayOfWeek() == day).findFirst().orElseThrow();
    }
    private List<Boolean> concurrent(Callable<?> first,Callable<?> second) throws Exception {
        var pool=Executors.newFixedThreadPool(2); var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures=new ArrayList<>();
            for(var action:List.of(first,second)) futures.add(pool.submit(() -> {
                ready.countDown();assertTrue(go.await(10,TimeUnit.SECONDS));
                try {action.call();return true;} catch(BusinessException expected) {return false;}
            }));
            assertTrue(ready.await(10,TimeUnit.SECONDS));go.countDown();
            return List.of(futures.get(0).get(20,TimeUnit.SECONDS),futures.get(1).get(20,TimeUnit.SECONDS));
        } finally {pool.shutdownNow();}
    }
    private List<Boolean> concurrent(Callable<?> first, Callable<?> second, Callable<?> third) throws Exception {
        var pool = Executors.newFixedThreadPool(3);
        var ready = new CountDownLatch(3);
        var go = new CountDownLatch(1);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (var action : List.of(first, second, third)) futures.add(pool.submit(() -> {
                ready.countDown();
                assertTrue(go.await(10, TimeUnit.SECONDS));
                try {
                    action.call();
                    return true;
                } catch (BusinessException expected) {
                    return false;
                }
            }));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            go.countDown();
            return List.of(futures.get(0).get(30, TimeUnit.SECONDS),
                    futures.get(1).get(30, TimeUnit.SECONDS),
                    futures.get(2).get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }
}
