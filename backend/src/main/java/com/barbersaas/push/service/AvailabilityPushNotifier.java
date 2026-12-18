package com.barbersaas.push.service;

import com.barbersaas.appointments.event.AvailableSlotCreatedEvent;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.availabilityinterest.entity.AvailabilityInterestEntity;
import com.barbersaas.availabilityinterest.enums.AvailabilityInterestStatus;
import com.barbersaas.availabilityinterest.repository.AvailabilityInterestRepository;
import com.barbersaas.appointments.service.AppointmentService;
import com.barbersaas.barbers.entity.BarberEntity;
import com.barbersaas.barbers.repository.BarberRepository;
import com.barbersaas.availableslot.entity.AvailableSlotEntity;
import com.barbersaas.availableslot.enums.AvailableSlotStatus;
import com.barbersaas.availableslot.service.AvailableSlotService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class AvailabilityPushNotifier {

    private static final Logger LOGGER = LoggerFactory.getLogger(AvailabilityPushNotifier.class);

    private final AvailabilityInterestRepository interestRepository;
    private final WebPushService webPushService;
    private final BarberRepository barberRepository;
    private final AppointmentService appointmentService;
    private final AvailableSlotService availableSlotService;

    public AvailabilityPushNotifier(
            AvailabilityInterestRepository interestRepository,
            WebPushService webPushService,
            BarberRepository barberRepository,
            AppointmentService appointmentService,
            AvailableSlotService availableSlotService) {
        this.interestRepository = interestRepository;
        this.webPushService = webPushService;
        this.barberRepository = barberRepository;
        this.appointmentService = appointmentService;
        this.availableSlotService = availableSlotService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notifyEligibleCustomers(AvailableSlotCreatedEvent event) {
        if (event.barberId() == null || event.availableSlotId() == null
                || event.availableDateTime() == null) {
            return;
        }

        appointmentService.lockAvailabilitySchedule(event.barberId());
        AvailableSlotEntity slot = availableSlotService.findByIdForUpdate(event.availableSlotId()).orElse(null);
        if (slot == null || slot.getStatus() != AvailableSlotStatus.AVAILABLE
                || !event.barberId().equals(slot.getBarber().getId())
                || !event.availableDateTime().equals(slot.getAvailableDateTime())) {
            return;
        }

        try {
            if (!appointmentService.getAvailableSlots(event.barberId(), event.availableDateTime().toLocalDate())
                    .contains(event.availableDateTime().toLocalTime())) {
                LOGGER.debug("Ignorando Push para vaga que deixou de estar disponível: {}.", event.availableSlotId());
                return;
            }
        } catch (RuntimeException exception) {
            LOGGER.warn("Não foi possível revalidar a vaga {}; envio ignorado.", event.availableSlotId());
            return;
        }

        BarberEntity eventBarber = barberRepository.findById(event.barberId())
                .orElse(null);
        if (eventBarber == null || eventBarber.getBarbershop() == null
                || eventBarber.getBarbershop().getId() == null) {
            LOGGER.warn("Ignorando notificação de vaga sem barbeiro/barbearia válida: {}.",
                    event.barberId());
            return;
        }

        for (AvailabilityInterestEntity interest : interestRepository.findEligibleInterests(
                AvailabilityInterestStatus.ACTIVE,
                AppointmentStatus.SCHEDULED,
                event.barberId(),
                event.availableDateTime())) {
            if (interest.getStatus() != AvailabilityInterestStatus.ACTIVE) {
                continue;
            }
            if (!belongsToEventBarbershop(eventBarber, interest, event)) {
                LOGGER.debug("Ignorando interesse {} de barbearia incompatível com a vaga {}.",
                        interest.getId(), event.availableSlotId());
                continue;
            }
            try {
                webPushService.sendAvailabilityNotification(
                        interest.getAppointment().getId(),
                        interest.getId(),
                        event.availableSlotId());
            } catch (RuntimeException exception) {
                LOGGER.warn("Não foi possível alertar o cliente {} sobre a vaga {}: {}.",
                        interest.getCustomer().getId(), event.availableDateTime(),
                        WebPushService.safeDiagnosticMessage(exception));
            }
        }
    }

    private boolean belongsToEventBarbershop(
            BarberEntity eventBarber,
            AvailabilityInterestEntity interest,
            AvailableSlotCreatedEvent event) {
        if (interest == null || interest.getCustomer() == null
                || interest.getCustomer().getId() == null
                || interest.getAppointment() == null
                || interest.getAppointment().getBarber() == null) {
            return false;
        }

        BarberEntity interestBarber = interest.getAppointment().getBarber();
        return event.barberId().equals(interestBarber.getId())
                && interestBarber.getBarbershop() != null
                && eventBarber.getBarbershop().getId()
                .equals(interestBarber.getBarbershop().getId());
    }
}
