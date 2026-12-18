package com.barbersaas.fixedappointments.service;

import com.barbersaas.fixedappointments.model.FixedAppointmentPattern;
import com.barbersaas.fixedappointments.model.FixedAppointmentWeekdayOrdinal;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FixedAppointmentPatternConflictDetectorTest {

    private final FixedAppointmentOccurrenceCalculator legacyCalculator = new FixedAppointmentOccurrenceCalculator();
    private final FixedAppointmentPatternConflictDetector detector = new FixedAppointmentPatternConflictDetector();

    @Test
    void patternComparisonMatchesOccurrenceExpansionAcrossTheFullFourHundredYearWindow() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate through = from.plusYears(400);
        List<PatternPair> pairs = List.of(
                new PatternPair(
                        FixedAppointmentPattern.weekly(DayOfWeek.WEDNESDAY, LocalTime.of(10, 0), from, null),
                        FixedAppointmentPattern.weekly(DayOfWeek.WEDNESDAY, LocalTime.of(10, 20), from, null)),
                new PatternPair(
                        FixedAppointmentPattern.weekly(DayOfWeek.WEDNESDAY, LocalTime.of(10, 0), from, null),
                        FixedAppointmentPattern.weekly(DayOfWeek.THURSDAY, LocalTime.of(10, 0), from, null)),
                new PatternPair(
                        FixedAppointmentPattern.monthly(29, LocalTime.of(9, 30), from, null),
                        FixedAppointmentPattern.weekly(DayOfWeek.TUESDAY, LocalTime.of(10, 0), from, null)),
                new PatternPair(
                        FixedAppointmentPattern.monthlyWeekday(FixedAppointmentWeekdayOrdinal.LAST,
                                DayOfWeek.SUNDAY, LocalTime.of(9, 30), from, null),
                        FixedAppointmentPattern.monthly(31, LocalTime.of(10, 0), from, null)),
                new PatternPair(
                        FixedAppointmentPattern.monthlyWeekday(FixedAppointmentWeekdayOrdinal.SECOND,
                                DayOfWeek.FRIDAY, LocalTime.of(10, 0), from, through),
                        FixedAppointmentPattern.monthlyWeekday(FixedAppointmentWeekdayOrdinal.THIRD,
                                DayOfWeek.THURSDAY, LocalTime.of(10, 0), from, through)));

        for (PatternPair pair : pairs) {
            var proposed = window(pair.proposed(), from, through, Set.of());
            var existing = window(pair.existing(), from, through, Set.of());

            assertEquals(legacyFirstConflict(proposed, existing), detector.firstConflict(proposed, existing),
                    () -> pair.toString());
        }
    }

    @Test
    void findsLeapDayConflictMoreThanThreeCenturiesInTheFuture() {
        LocalDate leapDay = LocalDate.of(2400, 2, 29);
        var proposed = window(FixedAppointmentPattern.monthly(29, LocalTime.of(10, 0), leapDay, leapDay),
                leapDay, leapDay, Set.of());
        var existing = window(FixedAppointmentPattern.weekly(DayOfWeek.TUESDAY, LocalTime.of(10, 20),
                leapDay, leapDay), leapDay, leapDay, Set.of());

        assertEquals(Optional.of(new FixedAppointmentPatternConflictDetector.Conflict(leapDay, leapDay)),
                detector.firstConflict(proposed, existing));
    }

    @Test
    void skippedOrOverriddenDatesDoNotHideLaterMonthlyConflicts() {
        LocalDate from = LocalDate.of(2026, 10, 1);
        LocalDate through = LocalDate.of(2027, 12, 31);
        LocalDate skipped = LocalDate.of(2026, 10, 14);
        var proposed = window(FixedAppointmentPattern.monthly(14, LocalTime.of(10, 0), from, through),
                from, through, Set.of(skipped));
        var existing = window(FixedAppointmentPattern.weekly(DayOfWeek.WEDNESDAY, LocalTime.of(10, 10),
                from, through), from, through, Set.of());

        assertEquals(Optional.of(new FixedAppointmentPatternConflictDetector.Conflict(
                        LocalDate.of(2027, 4, 14), LocalDate.of(2027, 4, 14))),
                detector.firstConflict(proposed, existing));
        assertEquals(legacyFirstConflict(proposed, existing), detector.firstConflict(proposed, existing));
    }

    @Test
    void activeDateBoundsAndEndDatesLimitTheComparedOccurrences() {
        LocalDate firstConflict = LocalDate.of(2026, 10, 14);
        var proposed = window(FixedAppointmentPattern.monthly(14, LocalTime.of(10, 0),
                firstConflict, firstConflict), firstConflict, firstConflict, Set.of());
        var existing = window(FixedAppointmentPattern.weekly(DayOfWeek.WEDNESDAY, LocalTime.of(10, 10),
                firstConflict.minusDays(30), firstConflict.minusDays(1)),
                firstConflict.minusDays(30), firstConflict.minusDays(1), Set.of());

        assertTrue(detector.firstConflict(proposed, existing).isEmpty());
    }

    @Test
    void oneOffOverrideConflictsWithTheRecurringPatternWithoutExpandingIt() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate through = from.plusYears(400);
        var proposed = window(FixedAppointmentPattern.monthlyWeekday(FixedAppointmentWeekdayOrdinal.LAST,
                DayOfWeek.MONDAY, LocalTime.of(10, 0), from, through), from, through, Set.of());

        assertEquals(Optional.of(LocalDate.of(2026, 2, 23)),
                detector.firstConflictWithOneOff(proposed,
                        LocalDateTime.of(2026, 2, 23, 10, 15), 30));
    }

    @Test
    void distantScheduleBlockConflictSkipsAnOverriddenOccurrence() {
        LocalDate first = LocalDate.of(2400, 1, 5);
        LocalDate next = first.plusWeeks(1);
        var recurring = window(FixedAppointmentPattern.weekly(DayOfWeek.WEDNESDAY,
                LocalTime.of(10, 0), first, null), first, first.plusYears(400), Set.of(first));

        assertEquals(Optional.of(next), detector.firstConflictWithInterval(recurring,
                next.atTime(10, 10), next.atTime(10, 40)));
    }

    @Test
    void distantAppointmentConflictUsesCustomTimeAndDuration() {
        LocalDate appointmentDate = LocalDate.of(2396, 2, 29);
        var recurring = window(FixedAppointmentPattern.monthly(29, LocalTime.of(15, 17),
                appointmentDate, null), appointmentDate, appointmentDate.plusYears(400), Set.of());

        assertEquals(Optional.of(appointmentDate), detector.firstConflictWithOneOff(recurring,
                appointmentDate.atTime(15, 46), 25));
        assertTrue(detector.firstConflictWithOneOff(recurring,
                appointmentDate.atTime(16, 0), 25).isEmpty());
    }

    private Optional<FixedAppointmentPatternConflictDetector.Conflict> legacyFirstConflict(
            FixedAppointmentPatternConflictDetector.PatternWindow proposed,
            FixedAppointmentPatternConflictDetector.PatternWindow existing) {
        Map<LocalDate, List<LocalDateTime>> existingByDate = new HashMap<>();
        legacyCalculator.occurrences(existing.pattern(), existing.fromInclusive(), existing.throughInclusive())
                .stream()
                .filter(item -> !existing.excludedDates().contains(item.toLocalDate()))
                .forEach(item -> existingByDate.computeIfAbsent(item.toLocalDate(), ignored -> new ArrayList<>()).add(item));

        Map<DayOfWeek, Integer> proposedDurations = durations();
        Map<DayOfWeek, Integer> existingDurations = durations();
        for (LocalDateTime proposedStart : legacyCalculator.occurrences(
                proposed.pattern(), proposed.fromInclusive(), proposed.throughInclusive())) {
            LocalDate proposedDate = proposedStart.toLocalDate();
            if (proposed.excludedDates().contains(proposedDate)) continue;
            for (LocalDate existingDate = proposedDate.minusDays(1);
                 !existingDate.isAfter(proposedDate.plusDays(1)); existingDate = existingDate.plusDays(1)) {
                if (existingDate.isBefore(existing.fromInclusive()) || existingDate.isAfter(existing.throughInclusive())
                        || existing.excludedDates().contains(existingDate)) continue;
                for (LocalDateTime existingStart : existingByDate.getOrDefault(existingDate, List.of())) {
                    if (overlaps(proposedStart, proposedDurations.get(proposedDate.getDayOfWeek()),
                            existingStart, existingDurations.get(existingDate.getDayOfWeek()))) {
                        return Optional.of(new FixedAppointmentPatternConflictDetector.Conflict(
                                proposedDate, existingDate));
                    }
                }
            }
        }
        return Optional.empty();
    }

    private FixedAppointmentPatternConflictDetector.PatternWindow window(FixedAppointmentPattern pattern,
                                                                          LocalDate from,
                                                                          LocalDate through,
                                                                          Set<LocalDate> excluded) {
        return new FixedAppointmentPatternConflictDetector.PatternWindow(
                pattern, from, through, durations(), excluded);
    }

    private Map<DayOfWeek, Integer> durations() {
        Map<DayOfWeek, Integer> result = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) result.put(day, day == DayOfWeek.MONDAY ? 40 : 30);
        return result;
    }

    private boolean overlaps(LocalDateTime first, int firstDuration, LocalDateTime second, int secondDuration) {
        return first.isBefore(second.plusMinutes(secondDuration))
                && first.plusMinutes(firstDuration).isAfter(second);
    }

    private record PatternPair(FixedAppointmentPattern proposed, FixedAppointmentPattern existing) { }
}
