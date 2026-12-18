package com.barbersaas.push.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Conditional(AppointmentReminderSchedulerCondition.class)
public class AppointmentReminderScheduler {

    private static final Logger LOGGER = LoggerFactory.getLogger(AppointmentReminderScheduler.class);
    private final AppointmentReminderService reminders;

    public AppointmentReminderScheduler(AppointmentReminderService reminders) {
        this.reminders = reminders;
    }

    @Scheduled(fixedDelay = 300_000L)
    public void run() {
        try {
            reminders.processDue();
        } catch (RuntimeException exception) {
            LOGGER.error("A execução automática dos lembretes falhou: {}.",
                    exception.getClass().getSimpleName());
        }
    }
}
