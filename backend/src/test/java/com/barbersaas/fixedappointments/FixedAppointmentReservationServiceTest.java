package com.barbersaas.fixedappointments;

import com.barbersaas.barbers.entity.BarberEntity;
import com.barbersaas.barberschedules.entity.BarberScheduleEntity;
import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.weeklyschedule.entity.WeeklyScheduleEntity;
import com.barbersaas.barberschedules.repository.BarberScheduleRepository;
import com.barbersaas.fixedappointments.entity.FixedAppointmentActiveWindowEntity;
import com.barbersaas.fixedappointments.entity.FixedAppointmentOccurrenceExceptionEntity;
import com.barbersaas.fixedappointments.entity.FixedAppointmentSeriesEntity;
import com.barbersaas.fixedappointments.model.FixedAppointmentExceptionType;
import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.fixedappointments.model.FixedAppointmentSeriesStatus;
import com.barbersaas.fixedappointments.repository.FixedAppointmentActiveWindowRepository;
import com.barbersaas.fixedappointments.repository.FixedAppointmentOccurrenceExceptionRepository;
import com.barbersaas.fixedappointments.repository.FixedAppointmentSeriesRepository;
import com.barbersaas.fixedappointments.service.FixedAppointmentOccurrenceCalculator;
import com.barbersaas.fixedappointments.service.FixedAppointmentReservationService;
import com.barbersaas.weeklyschedule.repository.WeeklyScheduleRepository;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FixedAppointmentReservationServiceTest {
    private final UUID barberId = UUID.randomUUID();
    private final FixedAppointmentSeriesEntity series = weeklySeries();
    private final FixedAppointmentSeriesRepository seriesRepository = mock(FixedAppointmentSeriesRepository.class);
    private final FixedAppointmentActiveWindowRepository windows = mock(FixedAppointmentActiveWindowRepository.class);
    private final FixedAppointmentOccurrenceExceptionRepository exceptions = mock(FixedAppointmentOccurrenceExceptionRepository.class);
    private final AppointmentRepository appointments = mock(AppointmentRepository.class);
    private final BarberScheduleRepository schedules = mock(BarberScheduleRepository.class);
    private final WeeklyScheduleRepository weekly = mock(WeeklyScheduleRepository.class);
    private final FixedAppointmentReservationService service = new FixedAppointmentReservationService(
            seriesRepository, windows, exceptions, appointments, schedules, weekly,
            new FixedAppointmentOccurrenceCalculator());

    @Test
    void recurringReservationConflictsAndAdjacentHalfOpenIntervalDoesNot() {
        prepareActiveSeries();

        assertTrue(service.hasConflict(barberId, at(10, 30), at(11, 0), null));
        assertFalse(service.hasConflict(barberId, at(11, 0), at(11, 30), null));
    }

    @Test
    void skippedOccurrenceDoesNotReserveItsOriginalTime() {
        prepareActiveSeries();
        var skipped = exception(FixedAppointmentExceptionType.SKIPPED, null);
        when(exceptions.findBySeriesIdInOrderBySeriesIdAscOriginalOccurrenceDateAsc(List.of(series.getId())))
                .thenReturn(List.of(skipped));

        assertFalse(service.hasConflict(barberId, at(10, 30), at(11, 0), null));
    }

    @Test
    void overrideReservesReplacementAndReleasesOriginalTime() {
        prepareActiveSeries();
        var override = exception(FixedAppointmentExceptionType.OVERRIDE,
                LocalDateTime.of(2026, 10, 22, 13, 0));
        when(exceptions.findBySeriesIdInOrderBySeriesIdAscOriginalOccurrenceDateAsc(List.of(series.getId())))
                .thenReturn(List.of(override));

        assertFalse(service.hasConflict(barberId, at(10, 30), at(11, 0), null));
        assertTrue(service.hasConflict(barberId,
                LocalDateTime.of(2026, 10, 22, 13, 0),
                LocalDateTime.of(2026, 10, 22, 13, 30), null));
    }

    @Test
    void pausedOrEndedSeriesDoesNotHoldFutureLogicalReservations() {
        series.setStatus(FixedAppointmentSeriesStatus.PAUSED);
        when(seriesRepository.findByBarberIdAndStatus(barberId, FixedAppointmentSeriesStatus.ACTIVE)).thenReturn(List.of());

        assertFalse(service.hasConflict(barberId, at(10, 30), at(11, 0), null));
    }

    @Test
    void materializedAppointmentKeepsItsDurationSnapshot() {
        prepareActiveSeries();
        AppointmentEntity appointment = new AppointmentEntity();
        appointment.setStatus(AppointmentStatus.SCHEDULED);
        appointment.setAppointmentDateTime(at(10, 30));
        appointment.setFixedAppointmentSeriesId(series.getId());
        appointment.setFixedOriginalOccurrenceDate(LocalDate.of(2026, 10, 21));
        appointment.setReservedDurationMinutes(45);
        when(appointments.findByFixedAppointmentSeriesIdAndAppointmentDateTimeBetweenOrderByAppointmentDateTimeAsc(
                series.getId(), LocalDate.of(2026, 10, 21).atStartOfDay(),
                LocalDate.of(2026, 10, 22).atStartOfDay().minusNanos(1))).thenReturn(List.of(appointment));

        var result = service.reservations(series, LocalDate.of(2026, 10, 21), LocalDate.of(2026, 10, 21));
        assertEquals(1, result.size());
        assertEquals(at(11, 15), result.get(0).end());
        assertEquals(45, result.get(0).materializedDurationMinutes());
    }

    @Test
    void changingDefaultDurationDoesNotRewriteOrBlockFixedAppointments() {
        prepareActiveSeries();
        var barber = new BarberEntity();
        barber.setId(barberId);
        var barberSchedule = new BarberScheduleEntity(barber, 30, 5);
        when(schedules.findByBarberId(barberId)).thenReturn(Optional.of(barberSchedule));
        for (DayOfWeek day : DayOfWeek.values()) {
            var weeklySchedule = new WeeklyScheduleEntity(barberSchedule, day,
                    LocalTime.of(9, 0), LocalTime.of(18, 0), true);
            weeklySchedule.setDefaultDurationMinutes(30);
            when(weekly.findByBarberScheduleIdAndDayOfWeek(null, day)).thenReturn(Optional.of(weeklySchedule));
        }

        service.validateWeeklyScheduleChange(barberId, DayOfWeek.WEDNESDAY, true,
                List.of(LocalTime.of(10, 30)), 45, null, null);

        var logical = service.reservations(series, LocalDate.of(2026, 10, 21), LocalDate.of(2026, 10, 21));
        assertEquals(at(11, 0), logical.get(0).end());
    }

    private void prepareActiveSeries() {
        org.mockito.Mockito.lenient().when(seriesRepository.findPotentialConflictCandidates(
                org.mockito.ArgumentMatchers.eq(barberId),
                org.mockito.ArgumentMatchers.eq(FixedAppointmentSeriesStatus.ACTIVE),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(FixedAppointmentExceptionType.OVERRIDE)))
                .thenReturn(List.of(series));
        var window = new FixedAppointmentActiveWindowEntity();
        window.setSeries(series);
        window.setStartsOn(LocalDate.of(2026, 10, 21));
        org.mockito.Mockito.lenient().when(windows.findBySeriesIdInOrderBySeriesIdAscStartsOnAsc(List.of(series.getId())))
                .thenReturn(List.of(window));
        org.mockito.Mockito.lenient().when(exceptions.findBySeriesIdInOrderBySeriesIdAscOriginalOccurrenceDateAsc(List.of(series.getId())))
                .thenReturn(List.of());
        when(schedules.findByBarberId(barberId)).thenReturn(Optional.empty());
    }

    private FixedAppointmentOccurrenceExceptionEntity exception(FixedAppointmentExceptionType type,
                                                                  LocalDateTime replacement) {
        var exception = new FixedAppointmentOccurrenceExceptionEntity();
        exception.setSeries(series);
        exception.setOriginalOccurrenceDate(LocalDate.of(2026, 10, 21));
        exception.setExceptionType(type);
        exception.setReplacementDateTime(replacement);
        return exception;
    }

    private FixedAppointmentSeriesEntity weeklySeries() {
        var entity = new FixedAppointmentSeriesEntity();
        entity.setId(UUID.randomUUID());
        var barber = new BarberEntity();
        barber.setId(barberId);
        entity.setBarber(barber);
        entity.setRecurrence(FixedAppointmentRecurrence.WEEKLY);
        entity.setDayOfWeek(DayOfWeek.WEDNESDAY);
        entity.setAppointmentTime(LocalTime.of(10, 30));
        entity.setStartDate(LocalDate.of(2026, 10, 21));
        entity.setStatus(FixedAppointmentSeriesStatus.ACTIVE);
        return entity;
    }

    private LocalDateTime at(int hour, int minute) {
        return LocalDateTime.of(2026, 10, 21, hour, minute);
    }
}
