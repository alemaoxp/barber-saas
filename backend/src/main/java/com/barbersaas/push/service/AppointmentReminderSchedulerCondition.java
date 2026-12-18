package com.barbersaas.push.service;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

final class AppointmentReminderSchedulerCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Environment environment = context.getEnvironment();
        return environment.getProperty("push.reminders.scheduler-enabled", Boolean.class, false)
                && environment.getProperty("push.enabled", Boolean.class, false)
                && StringUtils.hasText(environment.getProperty("push.vapid-public-key"))
                && StringUtils.hasText(environment.getProperty("push.vapid-private-key"))
                && StringUtils.hasText(environment.getProperty("push.vapid-subject"));
    }
}
