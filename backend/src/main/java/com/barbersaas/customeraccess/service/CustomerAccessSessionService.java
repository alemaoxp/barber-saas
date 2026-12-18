package com.barbersaas.customeraccess.service;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.customeraccess.entity.CustomerAccessSessionAppointmentEntity;
import com.barbersaas.customeraccess.entity.CustomerAccessSessionEntity;
import com.barbersaas.customeraccess.repository.CustomerAccessSessionAppointmentRepository;
import com.barbersaas.customeraccess.repository.CustomerAccessSessionRepository;
import com.barbersaas.customers.entity.CustomerEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
public class CustomerAccessSessionService {
    private static final Duration IDLE_LIFETIME = Duration.ofDays(90);
    private static final Duration ABSOLUTE_LIFETIME = Duration.ofDays(365);

    private final CustomerAccessSessionRepository sessions;
    private final CustomerAccessSessionAppointmentRepository grants;
    private final SecureRandom secureRandom;

    public CustomerAccessSessionService(CustomerAccessSessionRepository sessions,
                                        CustomerAccessSessionAppointmentRepository grants) {
        this.sessions = sessions;
        this.grants = grants;
        this.secureRandom = new SecureRandom();
    }

    public void validateCustomerForBooking(UUID barbershopId, UUID customerId, String existingRawToken) {
        findUsableSession(existingRawToken, barbershopId)
                .filter(session -> !session.getCustomerId().equals(customerId))
                .ifPresent(session -> { throw new CustomerAccessDeniedException(); });
    }

    public IssuedCustomerAccessSession issueForBooking(UUID barbershopId, CustomerEntity customer,
                                                       AppointmentEntity appointment, String existingRawToken) {
        validateAppointmentScope(barbershopId, customer, appointment);
        LocalDateTime now = LocalDateTime.now();
        Optional<CustomerAccessSessionEntity> existing = findUsableSession(existingRawToken, barbershopId);
        if (existing.isPresent() && !existing.get().getCustomerId().equals(customer.getId())) {
            throw new CustomerAccessDeniedException();
        }

        CustomerAccessSessionEntity session;
        String rawToken = null;
        if (existing.isPresent()) {
            session = touch(existing.get(), now);
        } else {
            rawToken = newRawToken();
            session = sessions.save(new CustomerAccessSessionEntity(
                    barbershopId,
                    customer.getId(),
                    hash(rawToken),
                    now,
                    now,
                    now.plus(IDLE_LIFETIME),
                    now.plus(ABSOLUTE_LIFETIME)));
        }
        grant(session, appointment, now);
        return new IssuedCustomerAccessSession(session.getId(), customer.getId(), barbershopId, rawToken);
    }

    public IssuedCustomerAccessSession issueForAppointments(UUID barbershopId, CustomerEntity customer,
                                                             Collection<AppointmentEntity> appointments) {
        if (appointments.isEmpty()) {
            throw new IllegalArgumentException("At least one appointment grant is required.");
        }
        appointments.forEach(appointment -> validateAppointmentScope(barbershopId, customer, appointment));

        LocalDateTime now = LocalDateTime.now();
        String rawToken = newRawToken();
        CustomerAccessSessionEntity session = sessions.save(new CustomerAccessSessionEntity(
                barbershopId,
                customer.getId(),
                hash(rawToken),
                now,
                now,
                now.plus(IDLE_LIFETIME),
                now.plus(ABSOLUTE_LIFETIME)));
        appointments.forEach(appointment -> grant(session, appointment, now));
        return new IssuedCustomerAccessSession(session.getId(), customer.getId(), barbershopId, rawToken);
    }

    public CustomerAccessSessionEntity requireActive(String rawToken, UUID barbershopId) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new CustomerAccessDeniedException();
        }
        LocalDateTime now = LocalDateTime.now();
        CustomerAccessSessionEntity session = sessions.findByTokenHashAndBarbershopId(hash(rawToken), barbershopId)
                .filter(value -> isActive(value, now))
                .orElseThrow(CustomerAccessDeniedException::new);
        return touch(session, now);
    }

    public CustomerAccessSessionEntity requireActiveAnywhere(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new CustomerAccessDeniedException();
        }
        LocalDateTime now = LocalDateTime.now();
        CustomerAccessSessionEntity session = sessions.findByTokenHash(hash(rawToken))
                .filter(value -> isActive(value, now))
                .orElseThrow(CustomerAccessDeniedException::new);
        return touch(session, now);
    }

    public void requireAppointmentAccess(UUID sessionId, UUID appointmentId) {
        LocalDateTime now = LocalDateTime.now();
        CustomerAccessSessionEntity session = sessions.findById(sessionId)
                .filter(value -> isActive(value, now))
                .orElseThrow(CustomerAccessDeniedException::new);
        touch(session, now);
        if (!grants.existsBySessionIdAndAppointmentId(sessionId, appointmentId)) {
            throw new CustomerAccessDeniedException();
        }
    }

    public List<UUID> appointmentIds(UUID sessionId) {
        return grants.findAllBySessionId(sessionId).stream()
                .map(CustomerAccessSessionAppointmentEntity::getAppointmentId)
                .toList();
    }

    public Map<UUID, Boolean> reminderSettings(UUID sessionId) {
        return grants.findAllBySessionId(sessionId).stream()
                .collect(Collectors.toMap(CustomerAccessSessionAppointmentEntity::getAppointmentId,
                        CustomerAccessSessionAppointmentEntity::isRemindersEnabled));
    }

    public void setAppointmentReminderConsent(UUID sessionId, UUID appointmentId, boolean enabled) {
        requireAppointmentAccess(sessionId, appointmentId);
        if (grants.updateRemindersEnabled(sessionId, appointmentId, enabled) != 1) {
            throw new CustomerAccessDeniedException();
        }
    }

    public void revoke(String rawToken, UUID barbershopId) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        sessions.findByTokenHashAndBarbershopId(hash(rawToken), barbershopId)
                .filter(value -> value.getRevokedAt() == null)
                .ifPresent(value -> {
                    value.setRevokedAt(now);
                    sessions.save(value);
                });
    }

    public void revokeAnywhere(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        sessions.findByTokenHash(hash(rawToken)).filter(value -> value.getRevokedAt() == null)
                .ifPresent(value -> {
                    value.setRevokedAt(now);
                    sessions.save(value);
                });
    }

    private Optional<CustomerAccessSessionEntity> findUsableSession(String rawToken, UUID barbershopId) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        LocalDateTime now = LocalDateTime.now();
        return sessions.findByTokenHashAndBarbershopId(hash(rawToken), barbershopId)
                .filter(value -> isActive(value, now));
    }

    private boolean isActive(CustomerAccessSessionEntity session, LocalDateTime now) {
        return session.getRevokedAt() == null
                && session.getExpiresAt().isAfter(now)
                && session.getAbsoluteExpiresAt().isAfter(now);
    }

    private CustomerAccessSessionEntity touch(CustomerAccessSessionEntity session, LocalDateTime now) {
        session.setLastUsedAt(now);
        LocalDateTime idleExpiry = now.plus(IDLE_LIFETIME);
        session.setExpiresAt(idleExpiry.isBefore(session.getAbsoluteExpiresAt())
                ? idleExpiry
                : session.getAbsoluteExpiresAt());
        return sessions.save(session);
    }

    private void validateAppointmentScope(UUID barbershopId, CustomerEntity customer, AppointmentEntity appointment) {
        if (customer.getId() == null
                || !customer.getId().equals(appointment.getCustomer().getId())
                || !barbershopId.equals(customer.getBarbershop().getId())
                || !barbershopId.equals(appointment.getBarber().getBarbershop().getId())) {
            throw new CustomerAccessDeniedException();
        }
    }

    private void grant(CustomerAccessSessionEntity session, AppointmentEntity appointment, LocalDateTime grantedAt) {
        grants.save(new CustomerAccessSessionAppointmentEntity(
                session.getId(), appointment.getId(), session.getCustomerId(),
                appointment.getBarber().getId(), session.getBarbershopId(), grantedAt));
    }

    private String newRawToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String rawToken) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }
}
