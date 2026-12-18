package com.barbersaas.push.service;

import com.barbersaas.push.enums.ReminderDeliveryStatus;
import com.barbersaas.push.enums.ReminderKind;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class ReminderClaimService {

    private static final String CLAIM_SQL = """
            INSERT INTO appointment_reminder_deliveries
                (id, appointment_id, appointment_date_time, kind,
                 endpoint_fingerprint, status, claimed_at)
            SELECT ?, appointment.id, appointment.appointment_date_time, ?, ?, 'CLAIMED', CURRENT_TIMESTAMP
            FROM appointments appointment
            WHERE appointment.id = ?
              AND appointment.status = 'SCHEDULED'
              AND appointment.appointment_date_time = ?
            ON CONFLICT (appointment_id, appointment_date_time, kind, endpoint_fingerprint) DO NOTHING
            RETURNING id
            """;

    private static final String COMPLETE_SQL = """
            UPDATE appointment_reminder_deliveries
            SET status = ?, completed_at = CURRENT_TIMESTAMP, diagnostic = ?
            WHERE id = ? AND status = 'CLAIMED'
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public ReminderClaimService(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public Optional<UUID> claim(
            UUID appointmentId,
            LocalDateTime appointmentDateTime,
            ReminderKind kind,
            String endpointFingerprint) {
        UUID deliveryId = UUID.randomUUID();
        List<UUID> claimed = transactions.execute(status -> jdbc.query(
                CLAIM_SQL,
                (result, row) -> result.getObject("id", UUID.class),
                deliveryId,
                kind.name(),
                endpointFingerprint,
                appointmentId,
                appointmentDateTime));
        return claimed == null || claimed.isEmpty()
                ? Optional.empty()
                : Optional.of(claimed.get(0));
    }

    public void complete(UUID deliveryId, ReminderDeliveryStatus status, String diagnostic) {
        if (status == ReminderDeliveryStatus.CLAIMED) {
            throw new IllegalArgumentException("A tentativa concluída não pode continuar CLAIMED.");
        }
        transactions.executeWithoutResult(transaction -> jdbc.update(
                COMPLETE_SQL,
                status.name(),
                safeDiagnostic(diagnostic),
                deliveryId));
    }

    public static String fingerprint(String endpoint) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(endpoint.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível.", exception);
        }
    }

    private static String safeDiagnostic(String diagnostic) {
        if (diagnostic == null || diagnostic.isBlank()) {
            return null;
        }
        String safe = diagnostic.replaceAll("https?://\\S+", "[redacted-url]")
                .replaceAll("(?i)(endpoint|auth|p256dh)(\\s*[=:]\\s*)\\S+", "$1$2[redacted]")
                .trim();
        return safe.substring(0, Math.min(160, safe.length()));
    }
}
