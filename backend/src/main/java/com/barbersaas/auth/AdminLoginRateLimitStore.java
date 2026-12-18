package com.barbersaas.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.OptionalInt;

@Repository
public class AdminLoginRateLimitStore {
    private static final String TABLE = "admin_login_rate_limit_buckets";
    private final JdbcTemplate jdbc;

    public AdminLoginRateLimitStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public IpAttempt recordIpAttempt(String keyHash, int windowMinutes, int maximumStoredAttempts) {
        deleteExpiredBatch();
        return jdbc.queryForObject("""
                WITH request_time AS (SELECT clock_timestamp() AS now)
                INSERT INTO admin_login_rate_limit_buckets
                    (bucket_type, key_hash, window_started_at, attempt_count, failure_count, blocked_until, expires_at)
                SELECT 'IP', ?, request_time.now, 1, 0, NULL,
                       request_time.now + (? * INTERVAL '1 minute')
                FROM request_time
                ON CONFLICT (bucket_type, key_hash) DO UPDATE SET
                    window_started_at = CASE
                        WHEN admin_login_rate_limit_buckets.expires_at <= EXCLUDED.window_started_at
                            THEN EXCLUDED.window_started_at
                        ELSE admin_login_rate_limit_buckets.window_started_at END,
                    attempt_count = CASE
                        WHEN admin_login_rate_limit_buckets.expires_at <= EXCLUDED.window_started_at
                            THEN 1
                        ELSE LEAST(admin_login_rate_limit_buckets.attempt_count + 1, ?) END,
                    failure_count = CASE
                        WHEN admin_login_rate_limit_buckets.expires_at <= EXCLUDED.window_started_at
                            THEN 0
                        ELSE admin_login_rate_limit_buckets.failure_count END,
                    blocked_until = CASE
                        WHEN admin_login_rate_limit_buckets.expires_at <= EXCLUDED.window_started_at
                            THEN NULL
                        ELSE admin_login_rate_limit_buckets.blocked_until END,
                    expires_at = CASE
                        WHEN admin_login_rate_limit_buckets.expires_at <= EXCLUDED.window_started_at
                            THEN EXCLUDED.expires_at
                        ELSE admin_login_rate_limit_buckets.expires_at END
                RETURNING attempt_count,
                    GREATEST(1, CEIL(EXTRACT(EPOCH FROM (expires_at - clock_timestamp())))::INTEGER)
                        AS retry_after_seconds
                """, (rs, row) -> new IpAttempt(rs.getInt("attempt_count"),
                rs.getInt("retry_after_seconds")), keyHash, windowMinutes, maximumStoredAttempts);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public OptionalInt activePairCooldownSeconds(String keyHash) {
        List<Integer> remaining = jdbc.query("""
                SELECT GREATEST(1, CEIL(EXTRACT(EPOCH FROM (blocked_until - clock_timestamp())))::INTEGER)
                FROM admin_login_rate_limit_buckets
                WHERE bucket_type = 'EMAIL_IP' AND key_hash = ?
                  AND expires_at > clock_timestamp()
                  AND blocked_until > clock_timestamp()
                """, (rs, row) -> rs.getInt(1), keyHash);
        return remaining.isEmpty() ? OptionalInt.empty() : OptionalInt.of(remaining.get(0));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordPairFailure(String keyHash, int windowMinutes, int threshold,
                                  int initialCooldownSeconds, int maxCooldownSeconds) {
        jdbc.update("""
                WITH request_time AS (SELECT clock_timestamp() AS now)
                INSERT INTO admin_login_rate_limit_buckets
                    (bucket_type, key_hash, window_started_at, attempt_count, failure_count, blocked_until, expires_at)
                SELECT 'EMAIL_IP', ?, request_time.now, 0, 1, NULL,
                       request_time.now + (? * INTERVAL '1 minute')
                FROM request_time
                ON CONFLICT (bucket_type, key_hash) DO UPDATE SET
                    window_started_at = CASE
                        WHEN admin_login_rate_limit_buckets.expires_at <= EXCLUDED.window_started_at
                            THEN EXCLUDED.window_started_at
                        ELSE admin_login_rate_limit_buckets.window_started_at END,
                    failure_count = CASE
                        WHEN admin_login_rate_limit_buckets.expires_at <= EXCLUDED.window_started_at
                            THEN 1
                        ELSE admin_login_rate_limit_buckets.failure_count + 1 END,
                    blocked_until = CASE
                        WHEN (CASE
                            WHEN admin_login_rate_limit_buckets.expires_at <= EXCLUDED.window_started_at THEN 1
                            ELSE admin_login_rate_limit_buckets.failure_count + 1 END) >= ?
                        THEN EXCLUDED.window_started_at + make_interval(secs => LEAST(?,
                            (? * POWER(2, LEAST((CASE
                                WHEN admin_login_rate_limit_buckets.expires_at <= EXCLUDED.window_started_at THEN 1
                                ELSE admin_login_rate_limit_buckets.failure_count + 1 END) - ?, 5)))::INTEGER))
                        ELSE NULL END,
                    expires_at = EXCLUDED.window_started_at + (? * INTERVAL '1 minute')
                """, keyHash, windowMinutes, threshold, maxCooldownSeconds,
                initialCooldownSeconds, threshold, windowMinutes);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void clearPairFailures(String keyHash) {
        jdbc.update("DELETE FROM " + TABLE + " WHERE bucket_type = 'EMAIL_IP' AND key_hash = ?", keyHash);
    }

    private void deleteExpiredBatch() {
        jdbc.update("""
                DELETE FROM admin_login_rate_limit_buckets
                WHERE (bucket_type, key_hash) IN (
                    SELECT bucket_type, key_hash
                    FROM admin_login_rate_limit_buckets
                    WHERE expires_at <= clock_timestamp()
                    ORDER BY expires_at
                    LIMIT 100
                )
                """);
    }

    public record IpAttempt(int count, int retryAfterSeconds) { }
}
