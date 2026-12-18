package com.barbersaas.fixedappointments.service;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.barberschedules.entity.BarberScheduleEntity;
import com.barbersaas.barberschedules.repository.BarberScheduleRepository;
import com.barbersaas.fixedappointments.entity.FixedAppointmentActiveWindowEntity;
import com.barbersaas.fixedappointments.entity.FixedAppointmentOccurrenceExceptionEntity;
import com.barbersaas.fixedappointments.entity.FixedAppointmentSeriesEntity;
import com.barbersaas.fixedappointments.model.FixedAppointmentExceptionType;
import com.barbersaas.fixedappointments.model.FixedAppointmentPattern;
import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.fixedappointments.model.FixedAppointmentSeriesStatus;
import com.barbersaas.fixedappointments.repository.FixedAppointmentActiveWindowRepository;
import com.barbersaas.fixedappointments.repository.FixedAppointmentOccurrenceExceptionRepository;
import com.barbersaas.fixedappointments.repository.FixedAppointmentSeriesRepository;
import com.barbersaas.weeklyschedule.entity.WeeklyScheduleEntity;
import com.barbersaas.weeklyschedule.repository.WeeklyScheduleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.DayOfWeek;
import java.util.EnumMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class FixedAppointmentReservationService {
    private final FixedAppointmentSeriesRepository seriesRepository;
    private final FixedAppointmentActiveWindowRepository activeWindowRepository;
    private final FixedAppointmentOccurrenceExceptionRepository exceptionRepository;
    private final AppointmentRepository appointmentRepository;
    private final BarberScheduleRepository barberScheduleRepository;
    private final WeeklyScheduleRepository weeklyScheduleRepository;
    private final FixedAppointmentOccurrenceCalculator calculator;

    public FixedAppointmentReservationService(
            FixedAppointmentSeriesRepository seriesRepository,
            FixedAppointmentActiveWindowRepository activeWindowRepository,
            FixedAppointmentOccurrenceExceptionRepository exceptionRepository,
            AppointmentRepository appointmentRepository,
            BarberScheduleRepository barberScheduleRepository,
            WeeklyScheduleRepository weeklyScheduleRepository,
            FixedAppointmentOccurrenceCalculator calculator) {
        this.seriesRepository = seriesRepository;
        this.activeWindowRepository = activeWindowRepository;
        this.exceptionRepository = exceptionRepository;
        this.appointmentRepository = appointmentRepository;
        this.barberScheduleRepository = barberScheduleRepository;
        this.weeklyScheduleRepository = weeklyScheduleRepository;
        this.calculator = calculator;
    }

    public boolean hasConflict(UUID barberId, LocalDateTime start, LocalDateTime end, UUID ignoredSeriesId) {
        LocalDate from = start.toLocalDate().minusDays(1);
        LocalDate through = end.toLocalDate();
        return reservations(barberId, from, through, ignoredSeriesId).stream()
                .anyMatch(reservation -> overlaps(start, end, reservation.start(), reservation.end()));
    }

    public List<Reservation> reservations(UUID barberId, LocalDate fromInclusive,
                                          LocalDate throughInclusive, UUID ignoredSeriesId) {
        if (throughInclusive.isBefore(fromInclusive)) return List.of();
        List<Reservation> result = new ArrayList<>();
        LocalDate rangeFrom = fromInclusive.minusDays(1);
        LocalDate rangeThrough = throughInclusive.plusDays(1);
        List<FixedAppointmentSeriesEntity> relevantSeries = seriesRepository.findPotentialConflictCandidates(
                        barberId, FixedAppointmentSeriesStatus.ACTIVE, rangeFrom, rangeThrough,
                        rangeFrom.atStartOfDay(), rangeThrough.plusDays(1).atStartOfDay(),
                        FixedAppointmentExceptionType.OVERRIDE).stream()
                .filter(item -> ignoredSeriesId == null || !ignoredSeriesId.equals(item.getId()))
                .toList();
        if (relevantSeries.isEmpty()) return List.of();

        List<UUID> seriesIds = relevantSeries.stream().map(FixedAppointmentSeriesEntity::getId).toList();
        Map<UUID, List<FixedAppointmentActiveWindowEntity>> windowsBySeries = activeWindowRepository
                .findBySeriesIdInOrderBySeriesIdAscStartsOnAsc(seriesIds).stream()
                .collect(Collectors.groupingBy(item -> item.getSeries().getId()));
        Map<UUID, List<FixedAppointmentOccurrenceExceptionEntity>> exceptionsBySeries = exceptionRepository
                .findBySeriesIdInOrderBySeriesIdAscOriginalOccurrenceDateAsc(seriesIds).stream()
                .collect(Collectors.groupingBy(item -> item.getSeries().getId()));

        for (FixedAppointmentSeriesEntity entity : relevantSeries) {
            result.addAll(reservations(entity, fromInclusive, throughInclusive,
                    windowsBySeries.getOrDefault(entity.getId(), List.of()),
                    exceptionsBySeries.getOrDefault(entity.getId(), List.of())));
        }
        return List.copyOf(result);
    }

    public void validateWeeklyScheduleChange(UUID barberId, DayOfWeek day, boolean working,
                                             List<java.time.LocalTime> nextSlots, int nextDuration,
                                             java.time.LocalTime breakStart, java.time.LocalTime breakEnd) {
        LocalDate today = LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo"));
        List<Reservation> affected = reservations(barberId, today, today.plusYears(400), null).stream()
                .filter(item -> item.start().getDayOfWeek() == day).toList();
        Set<java.time.LocalTime> starts = new HashSet<>(nextSlots);
        List<Reservation> proposed = new ArrayList<>();
        for (Reservation reservation : affected) {
            if (!working || !starts.contains(reservation.start().toLocalTime())) {
                throw new com.barbersaas.exception.BusinessException(
                        "A alteração removeria um horário reservado para cliente fixo em " + reservation.start().toLocalDate() + ".");
            }
            int duration = reservation.materializedDurationMinutes() == null
                    ? nextDuration : reservation.materializedDurationMinutes();
            LocalDateTime newEnd = reservation.start().plusMinutes(duration);
            if (newEnd.toLocalDate().isAfter(reservation.start().toLocalDate())) {
                throw new com.barbersaas.exception.BusinessException("A duração criaria uma reserva fixa que ultrapassa o dia.");
            }
            if (breakStart != null && reservation.start().toLocalTime().isBefore(breakEnd)
                    && newEnd.toLocalTime().isAfter(breakStart)) {
                throw new com.barbersaas.exception.BusinessException(
                        "A alteração colocaria uma reserva fixa dentro do intervalo de almoço em " + reservation.start().toLocalDate() + ".");
            }
            proposed.add(new Reservation(reservation.seriesId(), reservation.originalOccurrenceDate(),
                    reservation.start(), newEnd, reservation.materializedDurationMinutes()));
        }
        proposed.sort(java.util.Comparator.comparing(Reservation::start));
        LocalDateTime furthestEnd = null;
        for (Reservation reservation : proposed) {
            if (furthestEnd != null && reservation.start().isBefore(furthestEnd)) {
                throw new com.barbersaas.exception.BusinessException(
                        "A nova duração sobreporia uma reserva de cliente fixo em " + reservation.start().toLocalDate() + ".");
            }
            if (furthestEnd == null || reservation.end().isAfter(furthestEnd)) {
                furthestEnd = reservation.end();
            }
        }
    }

    public List<Reservation> reservations(FixedAppointmentSeriesEntity series,
                                          LocalDate fromInclusive,
                                          LocalDate throughInclusive) {
        // PAUSED and ENDED rules may still cover dates in a previously active window.
        // The windows, rather than the current status alone, determine which dates remain reserved.
        if (series.getStatus() == FixedAppointmentSeriesStatus.ACTIVE && throughInclusive.isBefore(fromInclusive)) {
            return List.of();
        }
        List<FixedAppointmentActiveWindowEntity> windows = activeWindowRepository
                .findBySeriesIdOrderByStartsOn(series.getId());
        List<FixedAppointmentOccurrenceExceptionEntity> exceptionRows = exceptionRepository.findBySeriesId(series.getId());
        return reservations(series, fromInclusive, throughInclusive, windows, exceptionRows);
    }

    private List<Reservation> reservations(FixedAppointmentSeriesEntity series,
                                           LocalDate fromInclusive,
                                           LocalDate throughInclusive,
                                           List<FixedAppointmentActiveWindowEntity> windows,
                                           List<FixedAppointmentOccurrenceExceptionEntity> exceptionRows) {
        FixedAppointmentPattern pattern = pattern(series);
        Map<LocalDate, FixedAppointmentOccurrenceExceptionEntity> exceptions = new HashMap<>();
        exceptionRows.forEach(row -> exceptions.put(row.getOriginalOccurrenceDate(), row));

        List<AppointmentEntity> materializedAppointments = appointmentRepository
                .findByFixedAppointmentSeriesIdAndAppointmentDateTimeBetweenOrderByAppointmentDateTimeAsc(
                        series.getId(), fromInclusive.atStartOfDay(),
                        throughInclusive.plusDays(1).atStartOfDay().minusNanos(1));
        Map<LocalDate, AppointmentEntity> appointmentsByOriginalDate = new HashMap<>();
        materializedAppointments.stream()
                .filter(item -> item.getFixedOriginalOccurrenceDate() != null)
                .forEach(item -> appointmentsByOriginalDate.put(item.getFixedOriginalOccurrenceDate(), item));

        Map<DayOfWeek, Integer> durations = reservationDurations(series);
        List<Reservation> result = new ArrayList<>();
        Set<LocalDate> processed = new HashSet<>();
        for (LocalDateTime occurrence : calculator.occurrences(pattern, fromInclusive, throughInclusive)) {
            LocalDate originalDate = occurrence.toLocalDate();
            if (!isActiveDate(series, windows, originalDate)) continue;
            processed.add(originalDate);
            addOccurrence(result, series, occurrence, originalDate, exceptions.get(originalDate),
                    appointmentsByOriginalDate.get(originalDate), fromInclusive, throughInclusive, durations);
        }

        // An override may move an occurrence into this range from its original date outside it.
        for (FixedAppointmentOccurrenceExceptionEntity exception : exceptionRows) {
            if (exception.getExceptionType() != FixedAppointmentExceptionType.OVERRIDE
                    || processed.contains(exception.getOriginalOccurrenceDate())
                    || !isRuleOccurrence(pattern, exception.getOriginalOccurrenceDate())
                    || !isActiveDate(series, windows, exception.getOriginalOccurrenceDate())) {
                continue;
            }
            addOccurrence(result, series, exception.getOriginalOccurrenceDate().atTime(series.getAppointmentTime()),
                    exception.getOriginalOccurrenceDate(), exception,
                    appointmentsByOriginalDate.get(exception.getOriginalOccurrenceDate()),
                    fromInclusive, throughInclusive, durations);
        }
        return List.copyOf(result);
    }

    public FixedAppointmentPattern pattern(FixedAppointmentSeriesEntity series) {
        return switch (series.getRecurrence()) {
            case WEEKLY -> FixedAppointmentPattern.weekly(series.getDayOfWeek(), series.getAppointmentTime(),
                    series.getStartDate(), series.getEndDate());
            case MONTHLY -> FixedAppointmentPattern.monthly(series.getDayOfMonth(), series.getAppointmentTime(),
                    series.getStartDate(), series.getEndDate());
            case MONTHLY_WEEKDAY -> FixedAppointmentPattern.monthlyWeekday(series.getWeekdayOrdinal(),
                    series.getDayOfWeek(), series.getAppointmentTime(), series.getStartDate(), series.getEndDate());
        };
    }

    private void addOccurrence(List<Reservation> result, FixedAppointmentSeriesEntity series,
                               LocalDateTime originalDateTime, LocalDate originalDate,
                               FixedAppointmentOccurrenceExceptionEntity exception,
                               AppointmentEntity materialized,
                               LocalDate fromInclusive, LocalDate throughInclusive,
                               Map<DayOfWeek, Integer> durations) {
        if (exception != null && exception.getExceptionType() == FixedAppointmentExceptionType.SKIPPED) return;
        if (materialized != null && materialized.getStatus() != AppointmentStatus.SCHEDULED) return;
        LocalDateTime start = materialized != null ? materialized.getAppointmentDateTime()
                : exception != null && exception.getExceptionType() == FixedAppointmentExceptionType.OVERRIDE
                    ? exception.getReplacementDateTime() : originalDateTime;
        if (start == null || start.toLocalDate().isBefore(fromInclusive)
                || start.toLocalDate().isAfter(throughInclusive)) return;
        Integer snapshot = materialized == null ? null : materialized.getReservedDurationMinutes();
        int duration = snapshot == null ? durations.getOrDefault(start.getDayOfWeek(), 30) : snapshot;
        result.add(new Reservation(series.getId(), originalDate, start, start.plusMinutes(duration), snapshot));
    }

    private Map<DayOfWeek, Integer> reservationDurations(FixedAppointmentSeriesEntity series) {
        Map<DayOfWeek, Integer> durations = new EnumMap<>(DayOfWeek.class);
        barberScheduleRepository.findByBarberId(series.getBarber().getId())
                .map(BarberScheduleEntity::getId)
                .ifPresent(scheduleId -> {
                    for (DayOfWeek day : DayOfWeek.values()) {
                        weeklyScheduleRepository.findByBarberScheduleIdAndDayOfWeek(scheduleId, day)
                                .map(WeeklyScheduleEntity::getDefaultDurationMinutes)
                                .filter(duration -> duration > 0)
                                .ifPresent(duration -> durations.put(day, duration));
                    }
                });
        return durations;
    }

    private boolean isActiveDate(FixedAppointmentSeriesEntity series,
                                 List<FixedAppointmentActiveWindowEntity> windows,
                                 LocalDate date) {
        if (windows.isEmpty()) {
            if (series.getStatus() != FixedAppointmentSeriesStatus.ACTIVE) return false;
            return !date.isBefore(series.getStartDate())
                    && (series.getEndDate() == null || !date.isAfter(series.getEndDate()));
        }
        return windows.stream().anyMatch(window -> !date.isBefore(window.getStartsOn())
                && (window.getEndsOn() == null || !date.isAfter(window.getEndsOn())));
    }

    private boolean isRuleOccurrence(FixedAppointmentPattern pattern, LocalDate date) {
        return !calculator.occurrences(pattern, date, date).isEmpty();
    }

    private boolean overlaps(LocalDateTime firstStart, LocalDateTime firstEnd,
                             LocalDateTime secondStart, LocalDateTime secondEnd) {
        return firstStart.isBefore(secondEnd) && firstEnd.isAfter(secondStart);
    }

    public record Reservation(UUID seriesId, LocalDate originalOccurrenceDate,
                              LocalDateTime start, LocalDateTime end,
                              Integer materializedDurationMinutes) { }
}
