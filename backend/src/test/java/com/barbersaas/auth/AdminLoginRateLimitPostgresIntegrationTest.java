package com.barbersaas.auth;

import com.barbersaas.appointments.service.PublicAppointmentRateLimiter;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Opt-in PostgreSQL integration test. It refuses to migrate unless the connection identity is
 * explicitly the throwaway database and data directory supplied by the test runner.
 */
@EnabledIfSystemProperty(named = "admin.login.rate-limit.pg-test", matches = "true")
class AdminLoginRateLimitPostgresIntegrationTest {
    private static final int EXPECTED_PORT = 55483;
    private static final String EXPECTED_DATABASE = "barber_rate_limit_test";
    private static AnnotationConfigApplicationContext context;
    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbc;
    private static AdminLoginRateLimiter limiter;
    private static PublicAppointmentRateLimiter publicAppointmentLimiter;
    private static AdminLoginHmacKey hmacKey;

    @BeforeAll
    static void connectOnlyAfterDisposableDatabasePreflight() throws Exception {
        String url = requiredProperty("admin.login.rate-limit.jdbc-url");
        String username = requiredProperty("admin.login.rate-limit.username");
        String password = System.getProperty("admin.login.rate-limit.password", "");
        Path expectedDirectory = Path.of(requiredProperty("admin.login.rate-limit.data-directory")).toRealPath();
        assertTrue(url.startsWith("jdbc:postgresql://127.0.0.1:"), "test JDBC host must be loopback only");
        assertTrue(url.endsWith("/" + EXPECTED_DATABASE), "test database name must be exact");
        assertFalse(url.contains(":5433/"), "main database port is forbidden");

        dataSource = new DriverManagerDataSource(url, username, password);
        try (Connection connection = dataSource.getConnection()) {
            var statement = connection.createStatement();
            var result = statement.executeQuery("SELECT current_database(), inet_server_port(), "
                    + "current_setting('data_directory'), version()");
            assertTrue(result.next());
            assertEquals(EXPECTED_DATABASE, result.getString(1));
            assertEquals(EXPECTED_PORT, result.getInt(2));
            assertEquals(expectedDirectory, Path.of(result.getString(3)).toRealPath());
            assertTrue(result.getString(4).contains("PostgreSQL"));
        }

        // The only migration is executed after the connection identity has been checked above.
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        context = new AnnotationConfigApplicationContext();
        context.registerBean(DataSource.class, () -> dataSource);
        context.register(RateLimitTestConfiguration.class);
        context.refresh();
        jdbc = context.getBean(JdbcTemplate.class);
        limiter = context.getBean(AdminLoginRateLimiter.class);
        publicAppointmentLimiter = context.getBean(PublicAppointmentRateLimiter.class);
        hmacKey = context.getBean(AdminLoginHmacKey.class);
    }

    @AfterAll
    static void closeContext() {
        if (context != null) context.close();
    }

    @BeforeEach
    void clearOnlyDisposableRateLimitRows() {
        jdbc.update("DELETE FROM admin_login_rate_limit_buckets");
    }

    @Test
    void ipLimitAllowsTenAndRejectsEleventhWithRetrySeconds() {
        for (int i = 0; i < 10; i++) limiter.consumeIpAttempt("192.0.2.10");

        AdminLoginRateLimitExceededException rejected = assertThrows(
                AdminLoginRateLimitExceededException.class,
                () -> limiter.consumeIpAttempt("192.0.2.10"));

        assertTrue(rejected.getRetryAfterSeconds() > 0 && rejected.getRetryAfterSeconds() <= 900);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM admin_login_rate_limit_buckets "
                + "WHERE bucket_type = 'IP' AND key_hash = ?", Integer.class, hmacKey.ipKey("192.0.2.10")));
        assertEquals(11, jdbc.queryForObject("SELECT attempt_count FROM admin_login_rate_limit_buckets "
                + "WHERE bucket_type = 'IP' AND key_hash = ?", Integer.class, hmacKey.ipKey("192.0.2.10")));
    }

    @Test
    void v10StoresOnlyHmacKeysAndHasBoundedExpiryIndex() {
        assertEquals(10, jdbc.queryForObject("SELECT MAX(installed_rank) FROM flyway_schema_history "
                + "WHERE success", Integer.class));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'admin_login_rate_limit_buckets' "
                        + "AND column_name IN ('key_hash', 'expires_at', 'blocked_until')",
                Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = 'admin_login_rate_limit_buckets' "
                + "AND column_name IN ('email', 'ip', 'remote_address')", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM pg_indexes "
                + "WHERE schemaname = 'public' AND tablename = 'admin_login_rate_limit_buckets' "
                + "AND indexname = 'idx_admin_login_rate_limit_expires_at'", Integer.class));
    }

    @Test
    void concurrentRequestsAtomicallyEnforceOneSharedIpLimit() throws Exception {
        int requests = 40;
        CountDownLatch ready = new CountDownLatch(requests);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(requests);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        limiter.consumeIpAttempt("192.0.2.11");
                        return true;
                    } catch (AdminLoginRateLimitExceededException exception) {
                        return false;
                    }
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int allowed = 0;
            for (Future<Boolean> result : results) if (result.get(30, TimeUnit.SECONDS)) allowed++;
            assertEquals(10, allowed);
            assertEquals(11, jdbc.queryForObject("SELECT attempt_count FROM "
                    + "admin_login_rate_limit_buckets WHERE bucket_type = 'IP' AND key_hash = ?",
                    Integer.class, hmacKey.ipKey("192.0.2.11")));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentFailuresForOneEmailAndIpAreNotLostAndDoNotBlockOtherPairs() throws Exception {
        int failures = 20;
        CountDownLatch ready = new CountDownLatch(failures);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(failures);
        String email = "admin@example.test";
        String ip = "192.0.2.15";
        try {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < failures; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    limiter.recordFailure(email, ip);
                    return null;
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (Future<?> result : results) result.get(30, TimeUnit.SECONDS);
            assertEquals(failures, jdbc.queryForObject("SELECT failure_count FROM "
                    + "admin_login_rate_limit_buckets WHERE bucket_type = 'EMAIL_IP' AND key_hash = ?",
                    Integer.class, hmacKey.emailIpKey(email, ip)));
            assertThrows(AdminLoginRateLimitExceededException.class,
                    () -> limiter.ensurePairNotCoolingDown(email, ip));
            assertDoesNotThrow(() -> limiter.ensurePairNotCoolingDown("other@example.test", ip));
            assertDoesNotThrow(() -> limiter.ensurePairNotCoolingDown(email, "192.0.2.16"));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void expiredIpAndPairCountersAreReset() {
        String ip = "192.0.2.12";
        for (int i = 0; i < 10; i++) limiter.consumeIpAttempt(ip);
        assertThrows(AdminLoginRateLimitExceededException.class, () -> limiter.consumeIpAttempt(ip));
        jdbc.update("UPDATE admin_login_rate_limit_buckets SET expires_at = clock_timestamp() - INTERVAL '1 second' "
                + "WHERE bucket_type = 'IP' AND key_hash = ?", hmacKey.ipKey(ip));
        assertDoesNotThrow(() -> limiter.consumeIpAttempt(ip));
        assertEquals(1, jdbc.queryForObject("SELECT attempt_count FROM admin_login_rate_limit_buckets "
                + "WHERE bucket_type = 'IP' AND key_hash = ?", Integer.class, hmacKey.ipKey(ip)));

        String email = "admin@example.test";
        for (int i = 0; i < 5; i++) limiter.recordFailure(email, "192.0.2.13");
        assertThrows(AdminLoginRateLimitExceededException.class,
                () -> limiter.ensurePairNotCoolingDown(email, "192.0.2.13"));
        jdbc.update("UPDATE admin_login_rate_limit_buckets SET expires_at = clock_timestamp() - INTERVAL '1 second' "
                        + "WHERE bucket_type = 'EMAIL_IP' AND key_hash = ?",
                hmacKey.emailIpKey(email, "192.0.2.13"));
        limiter.recordFailure(email, "192.0.2.13");
        assertDoesNotThrow(() -> limiter.ensurePairNotCoolingDown(email, "192.0.2.13"));
        assertEquals(1, jdbc.queryForObject("SELECT failure_count FROM admin_login_rate_limit_buckets "
                        + "WHERE bucket_type = 'EMAIL_IP' AND key_hash = ?",
                Integer.class, hmacKey.emailIpKey(email, "192.0.2.13")));
    }

    @Test
    void pairCooldownIncreasesAfterFurtherFailuresAndSuccessfulLoginClearsIt() {
        String email = "admin@example.test";
        String ip = "192.0.2.14";
        for (int i = 0; i < 5; i++) {
            limiter.recordFailure(i == 0 ? " Admin@example.test " : email, ip);
        }
        AdminLoginRateLimitExceededException first = assertThrows(AdminLoginRateLimitExceededException.class,
                () -> limiter.ensurePairNotCoolingDown(email, ip));
        assertTrue(first.getRetryAfterSeconds() <= 30);

        jdbc.update("UPDATE admin_login_rate_limit_buckets SET blocked_until = clock_timestamp() - INTERVAL '1 second' "
                + "WHERE bucket_type = 'EMAIL_IP' AND key_hash = ?", hmacKey.emailIpKey(email, ip));
        limiter.recordFailure(email, ip);
        AdminLoginRateLimitExceededException second = assertThrows(AdminLoginRateLimitExceededException.class,
                () -> limiter.ensurePairNotCoolingDown(email, ip));
        assertTrue(second.getRetryAfterSeconds() > 30 && second.getRetryAfterSeconds() <= 60);

        limiter.recordSuccess(email, ip);
        assertDoesNotThrow(() -> limiter.ensurePairNotCoolingDown(email, ip));
    }

    @Test
    void expiredRowsAreRemovedInBoundedBatchesAndOnlyRateLimitTableIsTouched() {
        for (int i = 0; i < 105; i++) {
            jdbc.update("INSERT INTO admin_login_rate_limit_buckets "
                            + "(bucket_type,key_hash,window_started_at,attempt_count,failure_count,expires_at) "
                            + "VALUES ('IP', ?, clock_timestamp() - INTERVAL '1 day', 1, 0, "
                            + "clock_timestamp() - INTERVAL '1 second')",
                    String.format("%064x", i));
        }

        limiter.consumeIpAttempt("192.0.2.17");

        assertEquals(5, jdbc.queryForObject("SELECT COUNT(*) FROM admin_login_rate_limit_buckets "
                + "WHERE expires_at <= clock_timestamp()", Integer.class));
    }

    @Test
    void publicAppointmentLimitsAllowTwentyPerTenMinutesAndRejectTheNextAttempt() {
        String ip = "192.0.2.41";
        for (int i = 0; i < 20; i++) publicAppointmentLimiter.consumeAttempt(ip);

        AdminLoginRateLimitExceededException rejected = assertThrows(
                AdminLoginRateLimitExceededException.class, () -> publicAppointmentLimiter.consumeAttempt(ip));

        assertTrue(rejected.getRetryAfterSeconds() > 0 && rejected.getRetryAfterSeconds() <= 600);
        assertEquals(21, attemptCount(hmacKey.publicAppointmentIpKey(ip, 10)));
        assertEquals(21, attemptCount(hmacKey.publicAppointmentIpKey(ip, 60)));
    }

    @Test
    void publicAppointmentHourlyLimitCountsAttemptsRejectedByTheShortWindow() throws Exception {
        String ip = "192.0.2.42";
        String hourlyHash = hmacKey.publicAppointmentIpKey(ip, 60);
        for (int i = 0; i < 40; i++) limiterStore().recordIpAttempt(hourlyHash, 60, 41);

        AdminLoginRateLimitExceededException rejected = assertThrows(
                AdminLoginRateLimitExceededException.class, () -> publicAppointmentLimiter.consumeAttempt(ip));

        assertTrue(rejected.getRetryAfterSeconds() > 0 && rejected.getRetryAfterSeconds() <= 3600);
        assertEquals(1, attemptCount(hmacKey.publicAppointmentIpKey(ip, 10)));
        assertEquals(41, attemptCount(hourlyHash));
    }

    @Test
    void concurrentPublicAppointmentAttemptsEnforceBothWindowsAtomically() throws Exception {
        int requests = 40;
        String ip = "192.0.2.43";
        CountDownLatch ready = new CountDownLatch(requests);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(requests);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        publicAppointmentLimiter.consumeAttempt(ip);
                        return true;
                    } catch (AdminLoginRateLimitExceededException exception) {
                        return false;
                    }
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int allowed = 0;
            for (Future<Boolean> result : results) if (result.get(30, TimeUnit.SECONDS)) allowed++;

            assertEquals(20, allowed);
            assertEquals(21, attemptCount(hmacKey.publicAppointmentIpKey(ip, 10)));
            assertEquals(40, attemptCount(hmacKey.publicAppointmentIpKey(ip, 60)));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void expiredPublicAppointmentWindowsResetWithoutResettingTheOtherWindow() {
        String ip = "192.0.2.44";
        for (int i = 0; i < 20; i++) publicAppointmentLimiter.consumeAttempt(ip);
        jdbc.update("UPDATE admin_login_rate_limit_buckets SET expires_at = clock_timestamp() - INTERVAL '1 second' "
                + "WHERE bucket_type = 'IP' AND key_hash = ?", hmacKey.publicAppointmentIpKey(ip, 10));

        assertDoesNotThrow(() -> publicAppointmentLimiter.consumeAttempt(ip));

        assertEquals(1, attemptCount(hmacKey.publicAppointmentIpKey(ip, 10)));
        assertEquals(21, attemptCount(hmacKey.publicAppointmentIpKey(ip, 60)));

        jdbc.update("UPDATE admin_login_rate_limit_buckets SET expires_at = clock_timestamp() - INTERVAL '1 second' "
                + "WHERE bucket_type = 'IP' AND key_hash = ?", hmacKey.publicAppointmentIpKey(ip, 60));
        assertDoesNotThrow(() -> publicAppointmentLimiter.consumeAttempt(ip));
        assertEquals(2, attemptCount(hmacKey.publicAppointmentIpKey(ip, 10)));
        assertEquals(1, attemptCount(hmacKey.publicAppointmentIpKey(ip, 60)));
    }

    private int attemptCount(String keyHash) {
        return jdbc.queryForObject("SELECT attempt_count FROM admin_login_rate_limit_buckets "
                + "WHERE bucket_type = 'IP' AND key_hash = ?", Integer.class, keyHash);
    }

    private AdminLoginRateLimitStore limiterStore() {
        return context.getBean(AdminLoginRateLimitStore.class);
    }

    private static String requiredProperty(String key) {
        String value = System.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing disposable test property: " + key);
        return value;
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class RateLimitTestConfiguration {
        @Bean JdbcTemplate jdbcTemplate(DataSource dataSource) { return new JdbcTemplate(dataSource); }
        @Bean PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }
        @Bean AdminLoginRateLimitStore store(JdbcTemplate jdbcTemplate) {
            return new AdminLoginRateLimitStore(jdbcTemplate);
        }
        @Bean AdminAuthProperties adminAuthProperties() {
            AdminAuthProperties properties = new AdminAuthProperties();
            properties.getRateLimit().setHmacSecret("isolated-test-secret-0123456789abcdef");
            return properties;
        }
        @Bean AdminLoginHmacKey adminLoginHmacKey(AdminAuthProperties properties) {
            return new AdminLoginHmacKey(properties, new org.springframework.core.env.StandardEnvironment());
        }
        @Bean AdminLoginRateLimiter adminLoginRateLimiter(AdminLoginRateLimitStore store,
                                                          AdminLoginHmacKey key,
                                                          AdminAuthProperties properties) {
            return new AdminLoginRateLimiter(store, key, properties);
        }
        @Bean PublicAppointmentRateLimiter publicAppointmentRateLimiter(AdminLoginRateLimitStore store,
                                                                         AdminLoginHmacKey key) {
            return new PublicAppointmentRateLimiter(store, key);
        }
    }
}
