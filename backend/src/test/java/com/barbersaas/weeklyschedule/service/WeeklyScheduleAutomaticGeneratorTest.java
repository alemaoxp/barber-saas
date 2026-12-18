package com.barbersaas.weeklyschedule.service;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WeeklyScheduleAutomaticGeneratorTest {

    @Test
    void generatesNonOverlappingAppointmentsThatFitBeforeClosing() {
        assertEquals(
                List.of(LocalTime.of(9, 10), LocalTime.of(9, 55), LocalTime.of(10, 40),
                        LocalTime.of(11, 25)),
                WeeklyScheduleService.generateAutomaticSlots(
                        LocalTime.of(9, 10), LocalTime.of(12, 10), 45, null, null));
    }

    @Test
    void restartsAfterLunchAndDoesNotGenerateAnIntervalAcrossLunch() {
        assertEquals(
                List.of(LocalTime.of(9, 0), LocalTime.of(10, 0), LocalTime.of(11, 0),
                        LocalTime.of(13, 15), LocalTime.of(14, 15), LocalTime.of(15, 15)),
                WeeklyScheduleService.generateAutomaticSlots(
                        LocalTime.of(9, 0), LocalTime.of(16, 15), 60,
                        LocalTime.of(12, 0), LocalTime.of(13, 15)));
    }

    @Test
    void rejectsInvalidDurationAndIncompleteLunchConfiguration() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> WeeklyScheduleService.generateAutomaticSlots(
                        LocalTime.of(9, 0), LocalTime.of(17, 0), 0, null, null));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> WeeklyScheduleService.generateAutomaticSlots(
                        LocalTime.of(9, 0), LocalTime.of(17, 0), 30,
                        LocalTime.of(12, 0), null));
    }
}
