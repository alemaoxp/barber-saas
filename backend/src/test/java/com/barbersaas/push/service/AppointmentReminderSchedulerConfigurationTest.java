package com.barbersaas.push.service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppointmentReminderSchedulerConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(context -> {
                context.getEnvironment().getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                context.getEnvironment().getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
            })
            .withUserConfiguration(SchedulerTestConfiguration.class);

    @Test
    void localProfileExplicitlyKeepsReminderSchedulerDisabled() throws IOException {
        assertTrue(resource("application-local.yml")
                .contains("scheduler-enabled: ${PUSH_REMINDERS_SCHEDULER_ENABLED:false}"));
        assertScheduler(false,
                "push.enabled=true", "push.vapid-public-key=test-public-key",
                "push.vapid-private-key=test-private-key",
                "push.vapid-subject=mailto:test@example.invalid",
                "push.reminders.scheduler-enabled=false");
    }

    @Test
    void productionProfileCanEnableSchedulerOnlyWithConfiguredWebPush() throws IOException {
        assertTrue(resource("application-prod.yml")
                .contains("scheduler-enabled: ${PUSH_REMINDERS_SCHEDULER_ENABLED:false}"));
        assertScheduler(true,
                "push.enabled=true", "push.vapid-public-key=test-public-key",
                "push.vapid-private-key=test-private-key",
                "push.vapid-subject=mailto:test@example.invalid",
                "push.reminders.scheduler-enabled=true");
    }

    @Test
    void schedulerIsDisabledWhenItsSettingIsMissing() {
        contextRunner.withPropertyValues(
                "push.enabled=true", "push.vapid-public-key=test-public-key",
                "push.vapid-private-key=test-private-key",
                "push.vapid-subject=mailto:test@example.invalid").run(context -> {
            assertNull(context.getEnvironment().getProperty("push.reminders.scheduler-enabled"));
            assertTrue(context.getBeansOfType(AppointmentReminderScheduler.class).isEmpty());
        });
    }

    @Test
    void schedulerIsDisabledWhenWebPushIsDisabledOrVapidIsIncomplete() {
        assertScheduler(false, "push.reminders.scheduler-enabled=true", "push.enabled=false");
        assertScheduler(false,
                "push.reminders.scheduler-enabled=true", "push.enabled=true",
                "push.vapid-subject=mailto:test@example.invalid");
    }

    private void assertScheduler(boolean expected, String... properties) {
        contextRunner.withPropertyValues(properties).run(context ->
                assertEquals(expected, !context.getBeansOfType(AppointmentReminderScheduler.class).isEmpty(),
                        "scheduler-enabled=" + context.getEnvironment()
                                .getProperty("push.reminders.scheduler-enabled")));
    }

    private String resource(String name) throws IOException {
        ClassPathResource resource = new ClassPathResource(name);
        try (var input = resource.getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Import(AppointmentReminderScheduler.class)
    static class SchedulerTestConfiguration {
        @Bean
        AppointmentReminderService appointmentReminderService() {
            return new AppointmentReminderService(null, null, null, null, null);
        }
    }
}
