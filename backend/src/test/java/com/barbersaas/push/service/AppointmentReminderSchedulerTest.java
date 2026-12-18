package com.barbersaas.push.service;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AppointmentReminderSchedulerTest {

    @Test
    void runsReminderProcessingEveryFiveMinutes() throws Exception {
        AtomicInteger processingCalls = new AtomicInteger();
        AppointmentReminderService reminders = new AppointmentReminderService(null, null, null, null, null) {
            @Override
            public void processDue() {
                processingCalls.incrementAndGet();
            }
        };
        AppointmentReminderScheduler scheduler = new AppointmentReminderScheduler(reminders);

        scheduler.run();

        assertEquals(1, processingCalls.get());
        Scheduled scheduled = AppointmentReminderScheduler.class
                .getMethod("run")
                .getAnnotation(Scheduled.class);
        assertEquals(300_000L, scheduled.fixedDelay());
    }
}
