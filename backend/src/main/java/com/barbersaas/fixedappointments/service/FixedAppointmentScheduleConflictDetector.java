package com.barbersaas.fixedappointments.service;

import com.barbersaas.fixedappointments.model.FixedAppointmentPattern;
import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.fixedappointments.model.FixedAppointmentWeekdayOrdinal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Checks a recurrence against a fixed weekly schedule without expanding a multi-century occurrence list. */
public final class FixedAppointmentScheduleConflictDetector {

    public ScheduleConflict firstConflict(FixedAppointmentPattern pattern,
                                          LocalDate throughInclusive,
                                          Set<LocalDate> replacedOrSkippedDates,
                                          Map<DayOfWeek, ScheduleDay> scheduleByDay) {
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(throughInclusive, "throughInclusive");
        Objects.requireNonNull(replacedOrSkippedDates, "replacedOrSkippedDates");
        Objects.requireNonNull(scheduleByDay, "scheduleByDay");

        LocalDate through = pattern.endDate() != null && pattern.endDate().isBefore(throughInclusive)
                ? pattern.endDate() : throughInclusive;
        if (through.isBefore(pattern.startDate())) return null;

        if (pattern.recurrence() == FixedAppointmentRecurrence.WEEKLY
                || pattern.recurrence() == FixedAppointmentRecurrence.MONTHLY_WEEKDAY) {
            ScheduleConflict scheduleConflict = conflictAt(pattern.dayOfWeek(), pattern.localTime(), scheduleByDay);
            if (scheduleConflict == null) return null;
            LocalDate date = nextOccurrenceOnOrAfter(pattern, pattern.startDate(), through);
            while (date != null) {
                if (!replacedOrSkippedDates.contains(date)) return new ScheduleConflict(date, scheduleConflict.kind());
                date = nextOccurrenceOnOrAfter(pattern, date.plusDays(1), through);
            }
            return null;
        }

        LocalDate date = nextOccurrenceOnOrAfter(pattern, pattern.startDate(), through);
        while (date != null) {
            if (!replacedOrSkippedDates.contains(date)) {
                ScheduleConflict conflict = conflictAt(date.getDayOfWeek(), pattern.localTime(), scheduleByDay);
                if (conflict != null) return new ScheduleConflict(date, conflict.kind());
            }
            date = nextOccurrenceOnOrAfter(pattern, date.plusDays(1), through);
        }
        return null;
    }

    public ScheduleConflict conflictAt(LocalDateTime start,
                                       Map<DayOfWeek, ScheduleDay> scheduleByDay) {
        Objects.requireNonNull(start, "start");
        return conflictAt(start.getDayOfWeek(), start.toLocalTime(), scheduleByDay);
    }

    private ScheduleConflict conflictAt(DayOfWeek day, LocalTime start,
                                        Map<DayOfWeek, ScheduleDay> scheduleByDay) {
        ScheduleDay schedule = Objects.requireNonNull(scheduleByDay.get(day), "Missing weekly schedule for " + day);
        if (!schedule.workingDay() || !schedule.slotTimes().contains(start)) {
            return new ScheduleConflict(null, ConflictKind.CLOSED_OR_OUTSIDE_GRID);
        }
        LocalTime end = start.plusMinutes(schedule.durationMinutes());
        if (schedule.breakStart() != null && start.isBefore(schedule.breakEnd())
                && end.isAfter(schedule.breakStart())) {
            return new ScheduleConflict(null, ConflictKind.BREAK);
        }
        return null;
    }

    private LocalDate nextOccurrenceOnOrAfter(FixedAppointmentPattern pattern,
                                               LocalDate fromInclusive,
                                               LocalDate throughInclusive) {
        if (fromInclusive.isAfter(throughInclusive)) return null;
        LocalDate first = fromInclusive.isBefore(pattern.startDate()) ? pattern.startDate() : fromInclusive;
        LocalDate last = pattern.endDate() != null && pattern.endDate().isBefore(throughInclusive)
                ? pattern.endDate() : throughInclusive;
        if (last.isBefore(first)) return null;

        if (pattern.recurrence() == FixedAppointmentRecurrence.WEEKLY) {
            LocalDate candidate = first.with(TemporalAdjusters.nextOrSame(pattern.dayOfWeek()));
            return candidate.isAfter(last) ? null : candidate;
        }

        YearMonth month = YearMonth.from(first);
        YearMonth lastMonth = YearMonth.from(last);
        while (!month.isAfter(lastMonth)) {
            LocalDate candidate = occurrenceInMonth(pattern, month);
            if (candidate != null && !candidate.isBefore(first) && !candidate.isAfter(last)) return candidate;
            month = month.plusMonths(1);
        }
        return null;
    }

    private LocalDate occurrenceInMonth(FixedAppointmentPattern pattern, YearMonth month) {
        if (pattern.recurrence() == FixedAppointmentRecurrence.MONTHLY) {
            return pattern.dayOfMonth() <= month.lengthOfMonth() ? month.atDay(pattern.dayOfMonth()) : null;
        }
        return pattern.weekdayOrdinal() == FixedAppointmentWeekdayOrdinal.LAST
                ? month.atEndOfMonth().with(TemporalAdjusters.previousOrSame(pattern.dayOfWeek()))
                : month.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(
                        pattern.weekdayOrdinal().weekNumber(), pattern.dayOfWeek()));
    }

    public record ScheduleDay(boolean workingDay, Set<LocalTime> slotTimes, int durationMinutes,
                              LocalTime breakStart, LocalTime breakEnd) {
        public ScheduleDay {
            slotTimes = Set.copyOf(slotTimes);
            if (durationMinutes < 1 || durationMinutes > 1440) {
                throw new IllegalArgumentException("Duration must be between 1 and 1440 minutes.");
            }
        }
    }

    public record ScheduleConflict(LocalDate date, ConflictKind kind) { }

    public enum ConflictKind { CLOSED_OR_OUTSIDE_GRID, BREAK }
}
