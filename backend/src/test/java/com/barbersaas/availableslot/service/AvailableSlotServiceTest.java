package com.barbersaas.availableslot.service;

import com.barbersaas.availableslot.entity.AvailableSlotEntity;
import com.barbersaas.availableslot.enums.AvailableSlotStatus;
import com.barbersaas.availableslot.repository.AvailableSlotRepository;
import com.barbersaas.barbers.entity.BarberEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AvailableSlotServiceTest {

    private static final UUID BARBER_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Mock
    private AvailableSlotRepository availableSlotRepository;

    private AvailableSlotService availableSlotService;
    private BarberEntity barber;

    @BeforeEach
    void setUp() {
        availableSlotService =
                new AvailableSlotService(availableSlotRepository);

        barber = new BarberEntity(
                "Barbeiro",
                "barbeiro@example.com",
                "(11) 99999-9999",
                "Corte",
                true
        );
        ReflectionTestUtils.setField(barber, "id", BARBER_ID);
    }

    @Test
    void registerAvailableSlotShouldCreateAvailableSlot() {
        LocalDateTime dateTime = LocalDateTime.of(2026, 9, 2, 10, 0);
        when(availableSlotRepository.findByBarberIdAndAvailableDateTimeForUpdate(
                BARBER_ID,
                dateTime
        )).thenReturn(Optional.empty());
        when(availableSlotRepository.save(any(AvailableSlotEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AvailableSlotService.AvailabilityRegistration registration =
                availableSlotService.registerAvailableSlot(
                        barber,
                        dateTime
                );
        AvailableSlotEntity slot = registration.slot();

        assertSame(barber, slot.getBarber());
        assertEquals(dateTime, slot.getAvailableDateTime());
        assertEquals(AvailableSlotStatus.AVAILABLE, slot.getStatus());
        org.junit.jupiter.api.Assertions.assertTrue(registration.becameAvailable());
        verify(availableSlotRepository).save(slot);
    }

    @Test
    void registerAvailableSlotShouldReuseAndRefreshAReleasedSlot() {
        LocalDateTime dateTime = LocalDateTime.of(2026, 9, 2, 10, 0);
        AvailableSlotEntity existingSlot =
                new AvailableSlotEntity(barber, dateTime);
        existingSlot.setStatus(AvailableSlotStatus.BOOKED);
        LocalDateTime firstRelease = LocalDateTime.now().minusDays(1);
        existingSlot.setCreatedAt(firstRelease);

        when(availableSlotRepository.findByBarberIdAndAvailableDateTimeForUpdate(
                BARBER_ID,
                dateTime
        )).thenReturn(Optional.of(existingSlot));
        when(availableSlotRepository.save(existingSlot))
                .thenReturn(existingSlot);

        AvailableSlotService.AvailabilityRegistration registration =
                availableSlotService.registerAvailableSlot(
                        barber,
                        dateTime
                );
        AvailableSlotEntity slot = registration.slot();

        assertSame(existingSlot, slot);
        org.junit.jupiter.api.Assertions.assertTrue(registration.becameAvailable());
        assertEquals(AvailableSlotStatus.AVAILABLE, slot.getStatus());
        org.junit.jupiter.api.Assertions.assertTrue(
                slot.getCreatedAt().isAfter(firstRelease));
        verify(availableSlotRepository).save(existingSlot);
    }

    @Test
    void registeringAlreadyAvailableSlotDoesNotCreateANewAvailabilityTransition() {
        LocalDateTime dateTime = LocalDateTime.of(2026, 9, 2, 10, 0);
        AvailableSlotEntity existingSlot = new AvailableSlotEntity(barber, dateTime);
        LocalDateTime originalCreatedAt = existingSlot.getCreatedAt();
        when(availableSlotRepository.findByBarberIdAndAvailableDateTimeForUpdate(BARBER_ID, dateTime))
                .thenReturn(Optional.of(existingSlot));

        AvailableSlotService.AvailabilityRegistration registration =
                availableSlotService.registerAvailableSlot(barber, dateTime);

        assertSame(existingSlot, registration.slot());
        assertEquals(AvailableSlotStatus.AVAILABLE, existingSlot.getStatus());
        assertEquals(originalCreatedAt, existingSlot.getCreatedAt());
        org.junit.jupiter.api.Assertions.assertFalse(registration.becameAvailable());
        org.mockito.Mockito.verify(availableSlotRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void bookingExistingAvailableSlotChangesItToBooked() {
        LocalDateTime dateTime = LocalDateTime.of(2026, 9, 2, 10, 0);
        AvailableSlotEntity existingSlot = new AvailableSlotEntity(barber, dateTime);
        when(availableSlotRepository.findByBarberIdAndAvailableDateTimeForUpdate(BARBER_ID, dateTime))
                .thenReturn(Optional.of(existingSlot));
        when(availableSlotRepository.save(existingSlot)).thenReturn(existingSlot);

        availableSlotService.markBookedIfPresent(BARBER_ID, dateTime);

        assertEquals(AvailableSlotStatus.BOOKED, existingSlot.getStatus());
        verify(availableSlotRepository).save(existingSlot);
    }
}
