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
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Compares recurring rules without materializing their occurrence lists. */
public final class FixedAppointmentPatternConflictDetector {
    private static final int MAX_RESERVATION_MINUTES = 24 * 60;

    public Optional<Conflict> firstConflict(PatternWindow proposed, PatternWindow existing) {
        validate(proposed);
        validate(existing);
        DateRange proposedRange = effectiveRange(proposed);
        DateRange existingRange = effectiveRange(existing);
        if (proposedRange == null || existingRange == null) return Optional.empty();

        if (proposed.pattern().recurrence() == FixedAppointmentRecurrence.WEEKLY
                && existing.pattern().recurrence() == FixedAppointmentRecurrence.WEEKLY) {
            return firstWeeklyConflict(proposed, proposedRange, existing, existingRange);
        }

        boolean anchorIsProposed = proposed.pattern().recurrence() != FixedAppointmentRecurrence.WEEKLY;
        PatternWindow anchor = anchorIsProposed ? proposed : existing;
        DateRange anchorRange = anchorIsProposed ? proposedRange : existingRange;
        PatternWindow other = anchorIsProposed ? existing : proposed;
        DateRange otherRange = anchorIsProposed ? existingRange : proposedRange;
        Conflict first = null;

        YearMonth month = YearMonth.from(anchorRange.from());
        YearMonth lastMonth = YearMonth.from(anchorRange.through());
        while (!month.isAfter(lastMonth)) {
            LocalDate anchorDate = occurrenceInMonth(anchor.pattern(), month);
            if (anchorDate != null && anchorRange.contains(anchorDate)
                    && !anchor.excludedDates().contains(anchorDate)) {
                for (int offset = -1; offset <= 1; offset++) {
                    LocalDate otherDate = anchorDate.plusDays(offset);
                    if (!otherRange.contains(otherDate) || other.excludedDates().contains(otherDate)
                            || !occursOn(other.pattern(), otherDate)) continue;
                    Conflict conflict = anchorIsProposed
                            ? new Conflict(anchorDate, otherDate)
                            : new Conflict(otherDate, anchorDate);
                    if (overlaps(conflict.proposedDate().atTime(proposed.pattern().localTime()),
                            duration(proposed, conflict.proposedDate()),
                            conflict.existingDate().atTime(existing.pattern().localTime()),
                            duration(existing, conflict.existingDate()))) {
                        first = earlier(first, conflict);
                    }
                }
            }
            month = month.plusMonths(1);
        }
        return Optional.ofNullable(first);
    }

    public Optional<LocalDate> firstConflictWithOneOff(PatternWindow recurring,
                                                        LocalDateTime oneOffStart,
                                                        int oneOffDurationMinutes) {
        Objects.requireNonNull(oneOffStart, "oneOffStart");
        validate(recurring);
        validateDuration(oneOffDurationMinutes);
        DateRange range = effectiveRange(recurring);
        if (range == null) return Optional.empty();

        LocalDate from = oneOffStart.toLocalDate().minusDays(1);
        LocalDate through = oneOffStart.plusMinutes(oneOffDurationMinutes).toLocalDate();
        LocalDate first = null;
        for (LocalDate date = from; !date.isAfter(through); date = date.plusDays(1)) {
            if (!range.contains(date) || recurring.excludedDates().contains(date)
                    || !occursOn(recurring.pattern(), date)) continue;
            LocalDateTime recurringStart = date.atTime(recurring.pattern().localTime());
            if (overlaps(recurringStart, duration(recurring, date), oneOffStart, oneOffDurationMinutes)
                    && (first == null || date.isBefore(first))) first = date;
        }
        return Optional.ofNullable(first);
    }

    public Optional<LocalDate> firstConflictWithInterval(PatternWindow recurring,
                                                          LocalDateTime intervalStart,
                                                          LocalDateTime intervalEnd) {
        Objects.requireNonNull(intervalStart, "intervalStart");
        Objects.requireNonNull(intervalEnd, "intervalEnd");
        if (!intervalStart.isBefore(intervalEnd)) {
            throw new IllegalArgumentException("The interval end must be after its start.");
        }
        validate(recurring);
        DateRange range = effectiveRange(recurring);
        if (range == null) return Optional.empty();

        LocalDate from = later(range.from(), intervalStart.toLocalDate().minusDays(1));
        LocalDate through = earlier(range.through(), intervalEnd.toLocalDate());
        LocalDate date = nextOccurrenceOnOrAfter(recurring.pattern(), from, through);
        while (date != null) {
            if (!recurring.excludedDates().contains(date)) {
                LocalDateTime start = date.atTime(recurring.pattern().localTime());
                if (!start.isBefore(intervalEnd)) return Optional.empty();
                if (start.isBefore(intervalEnd)
                        && start.plusMinutes(duration(recurring, date)).isAfter(intervalStart)) {
                    return Optional.of(date);
                }
            }
            date = nextOccurrenceOnOrAfter(recurring.pattern(), date.plusDays(1), through);
        }
        return Optional.empty();
    }

    private Optional<Conflict> firstWeeklyConflict(PatternWindow proposed, DateRange proposedRange,
                                                   PatternWindow existing, DateRange existingRange) {
        Conflict first = null;
        for (int offset = -1; offset <= 1; offset++) {
            if (proposed.pattern().dayOfWeek().plus(offset) != existing.pattern().dayOfWeek()) continue;
            LocalDate from = later(proposedRange.from(), existingRange.from().minusDays(offset));
            LocalDate through = earlier(proposedRange.through(), existingRange.through().minusDays(offset));
            if (through.isBefore(from)) continue;

            LocalDate proposedDate = from.with(TemporalAdjusters.nextOrSame(proposed.pattern().dayOfWeek()));
            LocalDateTime proposedStart = LocalDate.of(2024, 1, 1)
                    .with(TemporalAdjusters.nextOrSame(proposed.pattern().dayOfWeek()))
                    .atTime(proposed.pattern().localTime());
            LocalDateTime existingStart = proposedStart.toLocalDate().plusDays(offset)
                    .atTime(existing.pattern().localTime());
            if (!overlaps(proposedStart, duration(proposed, proposedStart.toLocalDate()),
                    existingStart, duration(existing, existingStart.toLocalDate()))) continue;

            while (!proposedDate.isAfter(through)) {
                LocalDate existingDate = proposedDate.plusDays(offset);
                if (!proposed.excludedDates().contains(proposedDate)
                        && !existing.excludedDates().contains(existingDate)) {
                    first = earlier(first, new Conflict(proposedDate, existingDate));
                    break;
                }
                proposedDate = proposedDate.plusWeeks(1);
            }
        }
        return Optional.ofNullable(first);
    }

    private Conflict earlier(Conflict first, Conflict candidate) {
        if (first == null) return candidate;
        return Comparator.comparing(Conflict::proposedDate)
                .thenComparing(Conflict::existingDate)
                .compare(candidate, first) < 0 ? candidate : first;
    }

    private DateRange effectiveRange(PatternWindow window) {
        LocalDate from = later(window.fromInclusive(), window.pattern().startDate());
        LocalDate through = earlier(window.throughInclusive(),
                window.pattern().endDate() == null ? window.throughInclusive() : window.pattern().endDate());
        return through.isBefore(from) ? null : new DateRange(from, through);
    }

    private LocalDate occurrenceInMonth(FixedAppointmentPattern pattern, YearMonth month) {
        if (pattern.recurrence() == FixedAppointmentRecurrence.MONTHLY) {
            return pattern.dayOfMonth() <= month.lengthOfMonth() ? month.atDay(pattern.dayOfMonth()) : null;
        }
        if (pattern.recurrence() == FixedAppointmentRecurrence.MONTHLY_WEEKDAY) {
            return pattern.weekdayOrdinal() == FixedAppointmentWeekdayOrdinal.LAST
                    ? month.atEndOfMonth().with(TemporalAdjusters.previousOrSame(pattern.dayOfWeek()))
                    : month.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(
                            pattern.weekdayOrdinal().weekNumber(), pattern.dayOfWeek()));
        }
        throw new IllegalArgumentException("A monthly pattern is required as the comparison anchor.");
    }

    private LocalDate nextOccurrenceOnOrAfter(FixedAppointmentPattern pattern,
                                               LocalDate fromInclusive,
                                               LocalDate throughInclusive) {
        if (fromInclusive.isAfter(throughInclusive)) return null;
        LocalDate first = later(fromInclusive, pattern.startDate());
        LocalDate last = pattern.endDate() == null ? throughInclusive : earlier(throughInclusive, pattern.endDate());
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

    private boolean occursOn(FixedAppointmentPattern pattern, LocalDate date) {
        return switch (pattern.recurrence()) {
            case WEEKLY -> date.getDayOfWeek() == pattern.dayOfWeek();
            case MONTHLY -> date.getDayOfMonth() == pattern.dayOfMonth();
            case MONTHLY_WEEKDAY -> date.equals(occurrenceInMonth(pattern, YearMonth.from(date)));
        };
    }

    private int duration(PatternWindow window, LocalDate date) {
        return window.durationMinutesByDay().getOrDefault(date.getDayOfWeek(), 30);
    }

    private void validate(PatternWindow window) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(window.pattern(), "pattern");
        Objects.requireNonNull(window.fromInclusive(), "fromInclusive");
        Objects.requireNonNull(window.throughInclusive(), "throughInclusive");
        Objects.requireNonNull(window.durationMinutesByDay(), "durationMinutesByDay");
        Objects.requireNonNull(window.excludedDates(), "excludedDates");
        if (window.throughInclusive().isBefore(window.fromInclusive())) {
            throw new IllegalArgumentException("The end of a pattern window cannot precede its start.");
        }
        for (int duration : window.durationMinutesByDay().values()) validateDuration(duration);
    }

    private void validateDuration(int durationMinutes) {
        if (durationMinutes < 1 || durationMinutes > MAX_RESERVATION_MINUTES) {
            throw new IllegalArgumentException("Reservation duration must be between 1 and 1440 minutes.");
        }
    }

    private boolean overlaps(LocalDateTime firstStart, int firstDuration,
                             LocalDateTime secondStart, int secondDuration) {
        return firstStart.isBefore(secondStart.plusMinutes(secondDuration))
                && firstStart.plusMinutes(firstDuration).isAfter(secondStart);
    }

    private LocalDate later(LocalDate first, LocalDate second) {
        return first.isAfter(second) ? first : second;
    }

    private LocalDate earlier(LocalDate first, LocalDate second) {
        return first.isBefore(second) ? first : second;
    }

    public record PatternWindow(FixedAppointmentPattern pattern, LocalDate fromInclusive,
                                LocalDate throughInclusive, Map<DayOfWeek, Integer> durationMinutesByDay,
                                Set<LocalDate> excludedDates) {
        public PatternWindow {
            durationMinutesByDay = Map.copyOf(durationMinutesByDay);
            excludedDates = Set.copyOf(excludedDates);
        }
    }

    public record Conflict(LocalDate proposedDate, LocalDate existingDate) { }

    private record DateRange(LocalDate from, LocalDate through) {
        private boolean contains(LocalDate date) {
            return !date.isBefore(from) && !date.isAfter(through);
        }
    }
}
