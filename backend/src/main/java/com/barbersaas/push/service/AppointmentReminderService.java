package com.barbersaas.push.service;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.push.entity.PushSubscriptionEntity;
import com.barbersaas.push.enums.ReminderDeliveryStatus;
import com.barbersaas.push.enums.ReminderKind;
import com.barbersaas.push.repository.PushSubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AppointmentReminderService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AppointmentReminderService.class);
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");

    private final AppointmentRepository appointments;
    private final PushSubscriptionRepository subscriptions;
    private final ReminderClaimService claims;
    private final WebPushService webPush;
    private final Clock clock;

    public AppointmentReminderService(
            AppointmentRepository appointments,
            PushSubscriptionRepository subscriptions,
            ReminderClaimService claims,
            WebPushService webPush,
            Clock clock) {
        this.appointments = appointments;
        this.subscriptions = subscriptions;
        this.claims = claims;
        this.webPush = webPush;
        this.clock = clock;
    }

    public void processDue() {
        if (!webPush.isEnabled()) {
            return;
        }

        LocalDateTime now = ZonedDateTime.now(clock.withZone(BUSINESS_ZONE)).toLocalDateTime();
        processWindow(ReminderKind.H24, now.plusHours(23), now.plusHours(24));
        processWindow(ReminderKind.H2, now.plusHours(1), now.plusHours(2));
    }

    private void processWindow(ReminderKind kind, LocalDateTime start, LocalDateTime end) {
        List<AppointmentEntity> due;
        try {
            due = appointments.findByStatusAndAppointmentDateTimeBetween(
                    AppointmentStatus.SCHEDULED, start, end);
        } catch (RuntimeException exception) {
            LOGGER.warn("Não foi possível consultar agendamentos para lembretes {}: {}.",
                    kind, exception.getClass().getSimpleName());
            return;
        }

        for (AppointmentEntity appointment : due) {
            if (appointment.getStatus() != AppointmentStatus.SCHEDULED
                    || appointment.getCustomer() == null
                    || appointment.getCustomer().getId() == null) {
                continue;
            }
            processAppointment(appointment, kind);
        }
    }

    private void processAppointment(AppointmentEntity appointment, ReminderKind kind) {
        List<PushSubscriptionEntity> targets;
        try {
            targets = subscriptions.findAllForReminderAppointment(
                    appointment.getId(), ZonedDateTime.now(clock.withZone(BUSINESS_ZONE)).toLocalDateTime());
        } catch (RuntimeException exception) {
            LOGGER.warn("Não foi possível carregar subscriptions para agendamento {}: {}.",
                    appointment.getId(), exception.getClass().getSimpleName());
            return;
        }

        for (PushSubscriptionEntity target : targets) {
            processTarget(appointment, kind, target);
        }
    }

    private void processTarget(
            AppointmentEntity appointment,
            ReminderKind kind,
            PushSubscriptionEntity target) {
        Optional<UUID> deliveryId;
        try {
            String fingerprint = ReminderClaimService.fingerprint(target.getEndpoint());
            deliveryId = claims.claim(
                    appointment.getId(), appointment.getAppointmentDateTime(), kind, fingerprint);
        } catch (RuntimeException exception) {
            LOGGER.warn("Não foi possível reservar lembrete {} do agendamento {}: {}.",
                    kind, appointment.getId(), exception.getClass().getSimpleName());
            return;
        }
        if (deliveryId.isEmpty()) {
            return;
        }

        UUID claimId = deliveryId.get();
        try {
            boolean stillCurrent = appointments.existsByIdAndStatusAndAppointmentDateTime(
                    appointment.getId(), AppointmentStatus.SCHEDULED,
                    appointment.getAppointmentDateTime());
            if (!stillCurrent) {
                claims.complete(claimId, ReminderDeliveryStatus.REJECTED,
                        "Appointment changed after reminder claim");
                return;
            }

            String payload = WebPushService.appointmentReminderPayload(
                    kind, appointment.getAppointmentDateTime().toLocalTime(), appointment.getId());
            ReminderDeliveryResult result = webPush.sendAppointmentReminder(target, payload);
            claims.complete(claimId, result.status(), result.diagnostic());
        } catch (RuntimeException exception) {
            completeUnknown(claimId, exception);
            LOGGER.warn("Falha isolada no lembrete {} do agendamento {}: {}.",
                    kind, appointment.getId(), exception.getClass().getSimpleName());
        }
    }

    private void completeUnknown(UUID claimId, RuntimeException exception) {
        try {
            claims.complete(claimId, ReminderDeliveryStatus.UNKNOWN,
                    exception.getClass().getSimpleName());
        } catch (RuntimeException completionException) {
            LOGGER.warn("Não foi possível atualizar o resultado de uma tentativa de lembrete: {}.",
                    completionException.getClass().getSimpleName());
        }
    }
}
