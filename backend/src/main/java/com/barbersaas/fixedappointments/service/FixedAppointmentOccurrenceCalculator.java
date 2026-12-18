package com.barbersaas.fixedappointments.service;

import com.barbersaas.fixedappointments.model.FixedAppointmentPattern;
import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.fixedappointments.model.FixedAppointmentWeekdayOrdinal;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Component
public class FixedAppointmentOccurrenceCalculator {

    public List<LocalDateTime> occurrences(FixedAppointmentPattern pattern,
                                          LocalDate fromInclusive,
                                          LocalDate throughInclusive) {
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(throughInclusive, "throughInclusive");
        if (throughInclusive.isBefore(fromInclusive)) {
            return List.of();
        }

        LocalDate firstDate = fromInclusive.isAfter(pattern.startDate())
                ? fromInclusive
                : pattern.startDate();
        LocalDate lastDate = pattern.endDate() != null && pattern.endDate().isBefore(throughInclusive)
                ? pattern.endDate()
                : throughInclusive;
        if (lastDate.isBefore(firstDate)) {
            return List.of();
        }

        return switch (pattern.recurrence()) {
            case WEEKLY -> weeklyOccurrences(pattern, firstDate, lastDate);
            case MONTHLY -> monthlyOccurrences(pattern, firstDate, lastDate);
            case MONTHLY_WEEKDAY -> monthlyWeekdayOccurrences(pattern, firstDate, lastDate);
        };
    }

    public boolean occursOn(FixedAppointmentPattern pattern, LocalDate date) {
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(date, "date");
        if (date.isBefore(pattern.startDate())
                || (pattern.endDate() != null && date.isAfter(pattern.endDate()))) return false;
        return switch (pattern.recurrence()) {
            case WEEKLY -> date.getDayOfWeek() == pattern.dayOfWeek();
            case MONTHLY -> date.getDayOfMonth() == pattern.dayOfMonth();
            case MONTHLY_WEEKDAY -> date.equals(occurrenceInMonth(pattern, YearMonth.from(date)));
        };
    }

    private List<LocalDateTime> weeklyOccurrences(FixedAppointmentPattern pattern,
                                                  LocalDate firstDate,
                                                  LocalDate lastDate) {
        List<LocalDateTime> result = new ArrayList<>();
        LocalDate occurrenceDate = firstDate.with(TemporalAdjusters.nextOrSame(pattern.dayOfWeek()));
        while (!occurrenceDate.isAfter(lastDate)) {
            result.add(occurrenceDate.atTime(pattern.localTime()));
            occurrenceDate = occurrenceDate.plusWeeks(1);
        }
        return List.copyOf(result);
    }

    private List<LocalDateTime> monthlyOccurrences(FixedAppointmentPattern pattern,
                                                   LocalDate firstDate,
                                                   LocalDate lastDate) {
        List<LocalDateTime> result = new ArrayList<>();
        YearMonth month = YearMonth.from(firstDate);
        YearMonth lastMonth = YearMonth.from(lastDate);
        while (!month.isAfter(lastMonth)) {
            if (pattern.dayOfMonth() <= month.lengthOfMonth()) {
                LocalDate occurrenceDate = month.atDay(pattern.dayOfMonth());
                if (!occurrenceDate.isBefore(firstDate) && !occurrenceDate.isAfter(lastDate)) {
                    result.add(occurrenceDate.atTime(pattern.localTime()));
                }
            }
            month = month.plusMonths(1);
        }
        return List.copyOf(result);
    }

    private List<LocalDateTime> monthlyWeekdayOccurrences(FixedAppointmentPattern pattern,
                                                          LocalDate firstDate,
                                                          LocalDate lastDate) {
        List<LocalDateTime> result = new ArrayList<>();
        YearMonth month = YearMonth.from(firstDate);
        YearMonth lastMonth = YearMonth.from(lastDate);
        while (!month.isAfter(lastMonth)) {
            LocalDate occurrenceDate = occurrenceInMonth(pattern, month);
            if (!occurrenceDate.isBefore(firstDate) && !occurrenceDate.isAfter(lastDate)) {
                result.add(occurrenceDate.atTime(pattern.localTime()));
            }
            month = month.plusMonths(1);
        }
        return List.copyOf(result);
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
}
