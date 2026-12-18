package com.barbersaas;

import com.barbersaas.configuration.ExplicitProfileInitializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.support.SpringFactoriesLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.TimeZone;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BarberSaasConfigurationTest {

    private final TimeZone originalTimeZone = TimeZone.getDefault();

    @AfterEach
    void restoreTimeZone() {
        TimeZone.setDefault(originalTimeZone);
    }

    @Test
    void developmentSeedIsRestrictedToTheLocalProfile() throws Exception {
        Class<?> seed = Class.forName(
                "com.barbersaas.barbershops.DevelopmentBarbershopSeed");
        Profile profile = seed.getAnnotation(Profile.class);

        assertTrue(profile != null);
        assertArrayEquals(new String[]{"local"}, profile.value());
    }

    @Test
    void applicationDoesNotDefaultToTheLocalProfile() throws IOException {
        String application = resource("application.yml");

        assertFalse(application.contains("default: local"));
    }

    @Test
    void startupProfileGuardRejectsMissingOrConflictingProfiles() throws Exception {
        assertThrows(IllegalStateException.class, () -> initializeProfileGuard());
        assertThrows(IllegalStateException.class, () -> initializeProfileGuard("local", "prod"));
        assertThrows(IllegalStateException.class, () -> initializeProfileGuard("test"));
    }

    @Test
    void startupProfileGuardAcceptsExplicitLocalAndProductionProfiles() throws Exception {
        assertDoesNotThrow(() -> initializeProfileGuard("local"));
        assertDoesNotThrow(() -> initializeProfileGuard("prod"));
        assertDoesNotThrow(() -> initializeProfileGuard("prod", "bootstrap"));
    }

    @Test
    void seedRemainsLocalButLegacyMigrationIsNotAutoRegisteredInAnyProfile() {
        Set<String> localBeans = startupRoutineBeanNames("local");
        Set<String> productionBeans = startupRoutineBeanNames("prod");

        assertTrue(localBeans.contains("developmentBarbershopSeed"));
        assertFalse(localBeans.contains("legacyAppointmentServiceMigration"));
        assertFalse(productionBeans.contains("developmentBarbershopSeed"));
        assertFalse(productionBeans.contains("legacyAppointmentServiceMigration"));
    }

    @Test
    void profileGuardIsRegisteredAsAnEarlyApplicationInitializer() throws IOException {
        assertTrue(SpringFactoriesLoader.forDefaultResourceLocation(getClass().getClassLoader())
                .load(org.springframework.context.ApplicationContextInitializer.class).stream()
                .anyMatch(initializer -> initializer instanceof ExplicitProfileInitializer));
    }

    @Test
    void localConfigurationRetainsTheExistingDevelopmentDefaults() throws IOException {
        String local = resource("application-local.yml");

        assertTrue(local.contains("jdbc:postgresql://localhost:5433/barberdb"));
        assertTrue(local.contains("optional:file:.env.local[.properties]"));
        assertTrue(local.contains("http://localhost:*"));
        assertTrue(local.contains("PUSH_TEST_ENABLED"));
        assertTrue(local.contains("ddl-auto: validate"));
        assertTrue(local.contains("baseline-on-migrate: false"));
        assertTrue(local.contains("org.hibernate.SQL: DEBUG"));
        assertTrue(local.contains("BasicBinder: TRACE"));
    }

    @Test
    void productionConfigurationRequiresExternalValuesAndDoesNotFallbackToLocal() throws IOException {
        String production = resource("application-prod.yml");
        String application = resource("application.yml");

        assertTrue(production.contains("${DB_URL}"));
        assertTrue(production.contains("${DB_USERNAME}"));
        assertTrue(production.contains("${DB_PASSWORD}"));
        assertTrue(production.contains("maximum-pool-size: ${DB_POOL_MAX_SIZE:5}"));
        assertTrue(production.contains("minimum-idle: ${DB_POOL_MIN_IDLE:0}"));
        assertTrue(production.contains("sslmode: verify-full"));
        assertTrue(production.contains("sslfactory: org.postgresql.ssl.DefaultJavaSSLFactory"));
        assertTrue(production.contains("${APP_CORS_ALLOWED_ORIGINS}"));
        assertTrue(production.contains("ddl-auto: validate"));
        assertTrue(application.contains("port: ${PORT:${SERVER_PORT:8080}}"));
        assertFalse(production.contains("localhost"));
        assertFalse(production.contains("PUSH_TEST_VAPID_PRIVATE_KEY"));
        assertFalse(production.contains("org.hibernate.SQL: DEBUG"));
        assertFalse(production.contains("BasicBinder: TRACE"));
    }

    @Test
    void applicationTimezoneCanBePinnedToBrazilianPilotZone() {
        BarberSaasBackendApplication.configureTimeZone("America/Sao_Paulo");

        assertEquals(ZoneId.of("America/Sao_Paulo"), ZoneId.systemDefault());
    }

    private String resource(String name) throws IOException {
        ClassPathResource resource = new ClassPathResource(name);
        try (var input = resource.getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void initializeProfileGuard(String... profiles) throws Exception {
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            if (profiles.length > 0) context.getEnvironment().setActiveProfiles(profiles);
            new ExplicitProfileInitializer().initialize(context);
        }
    }

    private Set<String> startupRoutineBeanNames(String profile) {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles(profile);
            context.scan("com.barbersaas.barbershops", "com.barbersaas.appointments.migration");
            return Set.of(context.getBeanDefinitionNames());
        }
    }
}
