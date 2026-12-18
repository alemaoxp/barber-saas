package com.barbersaas.scheduleblock.service;

import com.barbersaas.barberschedules.entity.BarberScheduleEntity;
import com.barbersaas.barberschedules.repository.BarberScheduleRepository;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.scheduleblock.dto.CreateScheduleBlockRequest;
import com.barbersaas.scheduleblock.dto.UpdateScheduleBlockRequest;
import com.barbersaas.scheduleblock.entity.ScheduleBlockEntity;
import com.barbersaas.scheduleblock.mapper.ScheduleBlockMapper;
import com.barbersaas.scheduleblock.repository.ScheduleBlockRepository;
import com.barbersaas.scheduleextras.entity.ScheduleExtraSlotEntity;
import com.barbersaas.scheduleextras.repository.ScheduleExtraSlotRepository;
import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScheduleBlockServiceTest {
    @Test
    void dateAdjustmentPreviewPreservesOccupiedExtrasAndOnlyMarksFreeExtrasRemovable() {
        var blocks = mock(ScheduleBlockRepository.class);
        var schedules = mock(BarberScheduleRepository.class);
        var appointments = mock(com.barbersaas.appointments.repository.AppointmentRepository.class);
        var extras = mock(ScheduleExtraSlotRepository.class);
        var barberId = UUID.randomUUID();
        var schedule = new BarberScheduleEntity();
        var date = LocalDate.of(2026, 10, 14);
        var occupiedExtra = new ScheduleExtraSlotEntity(schedule, date.atTime(20, 15));
        var freeExtra = new ScheduleExtraSlotEntity(schedule, date.atTime(21, 0));
        var appointment = new AppointmentEntity();
        appointment.setAppointmentDateTime(date.atTime(20, 0));
        appointment.setReservedDurationMinutes(30);
        appointment.setStatus(AppointmentStatus.SCHEDULED);

        when(schedules.findByBarberId(barberId)).thenReturn(Optional.of(schedule));
        when(blocks.findByBarberSchedule(schedule)).thenReturn(List.of());
        when(extras.findByBarberScheduleBarberIdAndSlotDateTimeBetweenOrderBySlotDateTime(
                barberId, date.atStartOfDay(), date.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(occupiedExtra, freeExtra));
        when(appointments.findByBarberIdAndAppointmentDateTimeBetween(eq(barberId), any(), any()))
                .thenAnswer(invocation -> {
                    LocalDateTime from = invocation.getArgument(1);
                    LocalDateTime to = invocation.getArgument(2);
                    LocalDateTime startsAt = appointment.getAppointmentDateTime();
                    return !startsAt.isBefore(from) && !startsAt.isAfter(to)
                            ? List.of(appointment)
                            : List.of();
                });
        var service = new ScheduleBlockService(blocks, schedules, new ScheduleBlockMapper(), appointments, extras);

        var preview = service.previewDateAdjustments(barberId, date);

        assertEquals(List.of(freeExtra.getSlotDateTime()),
                preview.removableExtras().stream().map(item -> item.startDateTime()).toList());
        var serialized = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().valueToTree(preview);
        assertEquals(1, serialized.path("preservedExtras").size());
        assertTrue(serialized.path("preservedExtras").get(0).path("description").asText()
                .contains("atendimento confirmado"));
    }

    @Test
    void invalidIntervalIsRejectedByCreateAndUpdateWithoutPersisting() {
        var blocks = mock(ScheduleBlockRepository.class);
        var schedules = mock(BarberScheduleRepository.class);
        var service = new ScheduleBlockService(blocks, schedules, new ScheduleBlockMapper(), mock(com.barbersaas.appointments.repository.AppointmentRepository.class));
        var barberId = UUID.randomUUID();
        var schedule = new BarberScheduleEntity();
        var blockId = UUID.randomUUID();
        var start = LocalDateTime.of(2026, 10, 14, 15, 0);
        when(schedules.findByBarberId(barberId)).thenReturn(Optional.of(schedule));
        when(blocks.findByIdAndBarberSchedule(blockId, schedule))
                .thenReturn(Optional.of(new ScheduleBlockEntity(schedule, start, start.plusHours(1), null)));
        for (var end : java.util.List.of(start, start.minusHours(2))) {
            assertThrows(BusinessException.class, () -> service.create(barberId,
                    new CreateScheduleBlockRequest(start, end, null)));
            assertThrows(BusinessException.class, () -> service.update(barberId, blockId,
                    new UpdateScheduleBlockRequest(start, end, null)));
        }
        verify(blocks, never()).save(any());
    }
}
