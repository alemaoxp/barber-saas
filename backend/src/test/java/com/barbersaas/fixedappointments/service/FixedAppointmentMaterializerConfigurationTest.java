package com.barbersaas.fixedappointments.service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FixedAppointmentMaterializerConfigurationTest {
    private static final String BEAN_NAME = "fixedAppointmentMaterializer";

    @Test
    void materializerIsEnabledByDefaultAndRetainsStartupAndHourlyTriggers() throws Exception {
        try (AnnotationConfigApplicationContext context = contextWith(null)) {
            assertTrue(context.getBeanFactory().containsBeanDefinition(BEAN_NAME));
            assertStartupTrigger();
            assertHourlyTrigger();
        }
    }

    @Test
    void materializerCanBeExplicitlyEnabled() {
        try (AnnotationConfigApplicationContext context = contextWith(true)) {
            assertEquals(1, context.getBeanFactory()
                    .getBeanNamesForType(FixedAppointmentMaterializer.class, true, false).length);
        }
    }

    @Test
    void disablingMaterializerPreventsBothTriggersFromBeingRegistered() {
        new ApplicationContextRunner()
                .withInitializer(context -> {
                    context.getEnvironment().getPropertySources()
                            .remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                    context.getEnvironment().getPropertySources()
                            .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                    context.getEnvironment().getPropertySources().addFirst(
                            new SystemEnvironmentPropertySource("test", Map.of(
                                    "FIXED_APPOINTMENTS_MATERIALIZER_ENABLED", "false")));
                })
                .withUserConfiguration(SchedulingTestConfiguration.class)
                .run(context -> {
                    assertTrue(context.getBeansOfType(FixedAppointmentMaterializer.class).isEmpty());
                    int scheduledTasks = context.getBeansOfType(ScheduledTaskHolder.class).values().stream()
                            .mapToInt(holder -> holder.getScheduledTasks().size()).sum();
                    assertEquals(0, scheduledTasks);
                });
    }

    private AnnotationConfigApplicationContext contextWith(Boolean enabled) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources()
                .remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        context.getEnvironment().getPropertySources()
                .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        if (enabled != null) {
            context.getEnvironment().getPropertySources().addFirst(
                    new SystemEnvironmentPropertySource("test", Map.of(
                            "FIXED_APPOINTMENTS_MATERIALIZER_ENABLED", enabled.toString())));
        }
        context.register(FixedAppointmentMaterializer.class);
        return context;
    }

    private void assertStartupTrigger() throws NoSuchMethodException {
        EventListener listener = FixedAppointmentMaterializer.class
                .getMethod("afterStartup").getAnnotation(EventListener.class);
        assertNotNull(listener);
        assertEquals(ApplicationReadyEvent.class, listener.value()[0]);
    }

    private void assertHourlyTrigger() throws NoSuchMethodException {
        Scheduled scheduled = FixedAppointmentMaterializer.class
                .getMethod("materializeDueOccurrences").getAnnotation(Scheduled.class);
        assertNotNull(scheduled);
        assertEquals(3_600_000L, scheduled.fixedDelay());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @Import(FixedAppointmentMaterializer.class)
    static class SchedulingTestConfiguration {
    }
}
