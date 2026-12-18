package com.barbersaas.fixedappointments.service;

import com.barbersaas.fixedappointments.model.FixedAppointmentPattern;
import com.barbersaas.fixedappointments.model.FixedAppointmentWeekdayOrdinal;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FixedAppointmentScheduleConflictDetectorTest {
    private final FixedAppointmentScheduleConflictDetector detector = new FixedAppointmentScheduleConflictDetector();
    private final FixedAppointmentOccurrenceCalculator legacy = new FixedAppointmentOccurrenceCalculator();

    @Test
    void weeklyRuleWithValidCustomSlotDoesNotScanOrRejectDistantOccurrences() {
        LocalDate start = LocalDate.of(2400, 1, 5);
        var pattern = FixedAppointmentPattern.weekly(DayOfWeek.WEDNESDAY, LocalTime.of(15, 17), start, null);
        Map<DayOfWeek, FixedAppointmentScheduleConflictDetector.ScheduleDay> schedule = schedule(
                LocalTime.of(15, 17), 43, null, null);

        assertNull(detector.firstConflict(pattern, start.plusYears(400), Set.of(), schedule));
    }

    @Test
    void weeklyRuleFindsTheFirstUnresolvedDistantGridConflict() {
        LocalDate first = LocalDate.of(2400, 1, 5);
        var pattern = FixedAppointmentPattern.weekly(DayOfWeek.WEDNESDAY, LocalTime.of(15, 17), first, null);
        Set<LocalDate> excluded = Set.of(first, first.plusWeeks(1));
        Map<DayOfWeek, FixedAppointmentScheduleConflictDetector.ScheduleDay> schedule = schedule(
                LocalTime.of(9, 30), 43, null, null);

        assertEquals(first.plusWeeks(2), detector.firstConflict(
                pattern, first.plusYears(400), excluded, schedule).date());
    }

    @Test
    void monthlyDayRuleMatchesOccurrenceExpansionAcrossLeapYearsAndWeekdaySchedules() {
        LocalDate start = LocalDate.of(2396, 1, 1);
        LocalDate through = start.plusYears(400);
        var pattern = FixedAppointmentPattern.monthly(29, LocalTime.of(15, 17), start, null);
        Map<DayOfWeek, FixedAppointmentScheduleConflictDetector.ScheduleDay> schedule = schedule(
                LocalTime.of(15, 17), 43, null, null);
        schedule.put(DayOfWeek.TUESDAY, new FixedAppointmentScheduleConflictDetector.ScheduleDay(
                true, Set.of(), 43, null, null));
        List<LocalDate> occurrences = legacy.occurrences(pattern, start, through).stream()
                .map(item -> item.toLocalDate()).toList();
        LocalDate expected = occurrences.stream().filter(date -> date.getDayOfWeek() == DayOfWeek.TUESDAY)
                .findFirst().orElseThrow();

        assertEquals(expected, detector.firstConflict(pattern, through, Set.of(), schedule).date());
        assertEquals(occurrences.stream().filter(date -> date.getDayOfWeek() == DayOfWeek.TUESDAY)
                        .skip(1).findFirst().orElseThrow(),
                detector.firstConflict(pattern, through, Set.of(expected), schedule).date());
    }

    @Test
    void monthlyWeekdayRuleKeepsBreakOverlapValidation() {
        LocalDate start = LocalDate.of(2400, 1, 1);
        var pattern = FixedAppointmentPattern.monthlyWeekday(FixedAppointmentWeekdayOrdinal.LAST,
                DayOfWeek.FRIDAY, LocalTime.of(13, 30), start, null);
        Map<DayOfWeek, FixedAppointmentScheduleConflictDetector.ScheduleDay> schedule = schedule(
                LocalTime.of(13, 30), 60, LocalTime.of(12, 0), LocalTime.of(14, 0));

        assertEquals(start.with(java.time.temporal.TemporalAdjusters.lastInMonth(DayOfWeek.FRIDAY)),
                detector.firstConflict(pattern, start.plusYears(400), Set.of(), schedule).date());
    }

    private Map<DayOfWeek, FixedAppointmentScheduleConflictDetector.ScheduleDay> schedule(
            LocalTime slot, int duration, LocalTime breakStart, LocalTime breakEnd) {
        Map<DayOfWeek, FixedAppointmentScheduleConflictDetector.ScheduleDay> result = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            result.put(day, new FixedAppointmentScheduleConflictDetector.ScheduleDay(
                    true, new HashSet<>(Set.of(slot)), duration, breakStart, breakEnd));
        }
        return result;
    }
}
