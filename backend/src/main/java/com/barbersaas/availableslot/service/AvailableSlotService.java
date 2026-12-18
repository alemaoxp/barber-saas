package com.barbersaas.availableslot.service;

import com.barbersaas.availableslot.entity.AvailableSlotEntity;
import com.barbersaas.availableslot.enums.AvailableSlotStatus;
import com.barbersaas.availableslot.repository.AvailableSlotRepository;
import com.barbersaas.barbers.entity.BarberEntity;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
public class AvailableSlotService {

    private final AvailableSlotRepository availableSlotRepository;

    public AvailableSlotService(
            AvailableSlotRepository availableSlotRepository) {

        this.availableSlotRepository =
                availableSlotRepository;
    }

    @Transactional
    public AvailableSlotEntity reserve(UUID slotId) {

        AvailableSlotEntity slot =
                availableSlotRepository.findByIdForUpdate(slotId)
                        .orElseThrow(() ->
                                new NotFoundException(
                                        "Vaga de antecipação não encontrada."
                                )
                        );

        if (slot.getStatus() != AvailableSlotStatus.AVAILABLE) {
            throw new BusinessException(
                    "Esta vaga não está mais disponível."
            );
        }

        slot.setStatus(
                AvailableSlotStatus.RESERVED
        );

        return availableSlotRepository.save(slot);
    }

    @Transactional
    public AvailabilityRegistration registerAvailableSlot(
            BarberEntity barber,
            LocalDateTime availableDateTime) {

        return availableSlotRepository
                .findByBarberIdAndAvailableDateTimeForUpdate(
                        barber.getId(),
                        availableDateTime
                )
                .map(slot -> {
                    if (slot.getStatus() == AvailableSlotStatus.AVAILABLE) {
                        return new AvailabilityRegistration(slot, false);
                    }
                    slot.setStatus(AvailableSlotStatus.AVAILABLE);
                    slot.setCreatedAt(LocalDateTime.now());
                    return new AvailabilityRegistration(availableSlotRepository.save(slot), true);
                })
                .orElseGet(() ->
                        new AvailabilityRegistration(availableSlotRepository.save(
                                new AvailableSlotEntity(
                                        barber,
                                        availableDateTime
                                )
                        ), true)
                );
    }

    @Transactional
    public AvailabilityRegistration recordNewAvailability(
            BarberEntity barber,
            LocalDateTime availableDateTime) {
        return availableSlotRepository.findByBarberIdAndAvailableDateTimeForUpdate(
                        barber.getId(), availableDateTime)
                .map(slot -> {
                    slot.setStatus(AvailableSlotStatus.AVAILABLE);
                    slot.setCreatedAt(LocalDateTime.now());
                    return new AvailabilityRegistration(availableSlotRepository.save(slot), true);
                })
                .orElseGet(() -> new AvailabilityRegistration(availableSlotRepository.save(
                        new AvailableSlotEntity(barber, availableDateTime)), true));
    }

    @Transactional
    public void markBookedIfPresent(UUID barberId, LocalDateTime appointmentDateTime) {
        availableSlotRepository.findByBarberIdAndAvailableDateTimeForUpdate(barberId, appointmentDateTime)
                .filter(slot -> slot.getStatus() != AvailableSlotStatus.BOOKED)
                .ifPresent(slot -> {
                    slot.setStatus(AvailableSlotStatus.BOOKED);
                    availableSlotRepository.save(slot);
                });
    }

    @Transactional
    public Optional<AvailableSlotEntity> findByIdForUpdate(UUID slotId) {
        return availableSlotRepository.findByIdForUpdate(slotId);
    }

    public record AvailabilityRegistration(AvailableSlotEntity slot, boolean becameAvailable) {
    }
}
