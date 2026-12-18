package com.barbersaas.fixedappointments;

import com.barbersaas.fixedappointments.model.FixedAppointmentPattern;
import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.fixedappointments.model.FixedAppointmentWeekdayOrdinal;
import com.barbersaas.fixedappointments.service.FixedAppointmentOccurrenceCalculator;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RecurringOccurrenceCalculatorTest {

    private final FixedAppointmentOccurrenceCalculator calculator = new FixedAppointmentOccurrenceCalculator();

    @Test
    void weeklyOccurrencesUseSelectedWeekdayAndInclusiveDateBounds() {
        var pattern = FixedAppointmentPattern.weekly(
                DayOfWeek.WEDNESDAY, LocalTime.of(10, 30),
                LocalDate.of(2026, 10, 7), LocalDate.of(2026, 10, 21));

        assertEquals(List.of(
                        LocalDateTime.of(2026, 10, 7, 10, 30),
                        LocalDateTime.of(2026, 10, 14, 10, 30),
                        LocalDateTime.of(2026, 10, 21, 10, 30)),
                calculator.occurrences(pattern, LocalDate.of(2026, 10, 7), LocalDate.of(2026, 10, 21)));
    }

    @Test
    void monthlyDayThirtyOneSkipsMonthsWithoutThatDate() {
        var pattern = FixedAppointmentPattern.monthly(
                31, LocalTime.of(9, 30), LocalDate.of(2026, 1, 31), null);

        assertEquals(List.of(
                        LocalDateTime.of(2026, 1, 31, 9, 30),
                        LocalDateTime.of(2026, 3, 31, 9, 30),
                        LocalDateTime.of(2026, 5, 31, 9, 30)),
                calculator.occurrences(pattern, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 5, 31)));
    }

    @Test
    void monthlyDayTwentyNineIncludesLeapDayButSkipsNonLeapFebruary() {
        var pattern = FixedAppointmentPattern.monthly(
                29, LocalTime.of(11, 0), LocalDate.of(2027, 1, 1), LocalDate.of(2028, 3, 31));

        assertEquals(List.of(
                        LocalDateTime.of(2027, 1, 29, 11, 0),
                        LocalDateTime.of(2027, 3, 29, 11, 0),
                        LocalDateTime.of(2027, 4, 29, 11, 0),
                        LocalDateTime.of(2027, 5, 29, 11, 0),
                        LocalDateTime.of(2027, 6, 29, 11, 0),
                        LocalDateTime.of(2027, 7, 29, 11, 0),
                        LocalDateTime.of(2027, 8, 29, 11, 0),
                        LocalDateTime.of(2027, 9, 29, 11, 0),
                        LocalDateTime.of(2027, 10, 29, 11, 0),
                        LocalDateTime.of(2027, 11, 29, 11, 0),
                        LocalDateTime.of(2027, 12, 29, 11, 0),
                        LocalDateTime.of(2028, 1, 29, 11, 0),
                        LocalDateTime.of(2028, 2, 29, 11, 0),
                        LocalDateTime.of(2028, 3, 29, 11, 0)),
                calculator.occurrences(pattern, LocalDate.of(2027, 1, 29), LocalDate.of(2028, 3, 29)));
    }

    @Test
    void monthlySecondFridayRecursAcrossMonths() {
        var pattern = FixedAppointmentPattern.monthlyWeekday(
                FixedAppointmentWeekdayOrdinal.SECOND, DayOfWeek.FRIDAY, LocalTime.of(10, 30),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 4, 30));

        assertEquals(List.of(
                        LocalDateTime.of(2026, 1, 9, 10, 30),
                        LocalDateTime.of(2026, 2, 13, 10, 30),
                        LocalDateTime.of(2026, 3, 13, 10, 30),
                        LocalDateTime.of(2026, 4, 10, 10, 30)),
                calculator.occurrences(pattern, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 4, 30)));
    }

    @Test
    void monthlyWeekdaySupportsFirstThroughFourthOccurrences() {
        assertEquals(List.of(
                        LocalDateTime.of(2026, 1, 2, 9, 30),
                        LocalDateTime.of(2026, 1, 9, 9, 30),
                        LocalDateTime.of(2026, 1, 16, 9, 30),
                        LocalDateTime.of(2026, 1, 23, 9, 30)),
                List.of(
                        occurrence(FixedAppointmentWeekdayOrdinal.FIRST),
                        occurrence(FixedAppointmentWeekdayOrdinal.SECOND),
                        occurrence(FixedAppointmentWeekdayOrdinal.THIRD),
                        occurrence(FixedAppointmentWeekdayOrdinal.FOURTH)));
    }

    @Test
    void lastWeekdayResolvesForMonthsWithFourAndFiveOccurrences() {
        var pattern = FixedAppointmentPattern.monthlyWeekday(
                FixedAppointmentWeekdayOrdinal.LAST, DayOfWeek.MONDAY, LocalTime.of(11, 0),
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 31));

        assertEquals(List.of(
                        LocalDateTime.of(2026, 2, 23, 11, 0),
                        LocalDateTime.of(2026, 3, 30, 11, 0)),
                calculator.occurrences(pattern, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 31)));
    }

    @Test
    void monthlyWeekdaySkipsMatchingDateBeforeStartDateWithinFirstMonth() {
        var pattern = FixedAppointmentPattern.monthlyWeekday(
                FixedAppointmentWeekdayOrdinal.SECOND, DayOfWeek.FRIDAY, LocalTime.of(10, 30),
                LocalDate.of(2026, 1, 10), LocalDate.of(2026, 2, 28));

        assertEquals(List.of(LocalDateTime.of(2026, 2, 13, 10, 30)),
                calculator.occurrences(pattern, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 28)));
    }

    @Test
    void noOccurrenceIsReturnedOutsideTheEffectiveOrRequestedDateRange() {
        var pattern = FixedAppointmentPattern.weekly(
                DayOfWeek.MONDAY, LocalTime.NOON,
                LocalDate.of(2026, 10, 12), LocalDate.of(2026, 10, 26));

        assertEquals(List.of(), calculator.occurrences(
                pattern, LocalDate.of(2026, 10, 13), LocalDate.of(2026, 10, 18)));
    }

    @Test
    void patternRejectsInconsistentFrequencyFields() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                new FixedAppointmentPattern(FixedAppointmentRecurrence.WEEKLY, null, 15,
                        LocalTime.NOON, LocalDate.of(2026, 10, 1), null));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                new FixedAppointmentPattern(FixedAppointmentRecurrence.MONTHLY, DayOfWeek.MONDAY, null,
                        LocalTime.NOON, LocalDate.of(2026, 10, 1), null));
    }

    private LocalDateTime occurrence(FixedAppointmentWeekdayOrdinal ordinal) {
        var pattern = FixedAppointmentPattern.monthlyWeekday(
                ordinal, DayOfWeek.FRIDAY, LocalTime.of(9, 30),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
        return calculator.occurrences(pattern, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)).get(0);
    }
}
