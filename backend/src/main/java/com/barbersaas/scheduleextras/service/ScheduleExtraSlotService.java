package com.barbersaas.scheduleextras.service;

import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.exception.NotFoundException;
import com.barbersaas.scheduleblock.service.ScheduleBlockService;
import com.barbersaas.scheduleextras.dto.*;
import com.barbersaas.scheduleextras.entity.ScheduleExtraSlotEntity;
import com.barbersaas.scheduleextras.repository.ScheduleExtraSlotRepository;
import com.barbersaas.weeklyschedule.service.WeeklyScheduleService;
import com.barbersaas.fixedappointments.service.FixedAppointmentReservationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class ScheduleExtraSlotService {
    private final ScheduleExtraSlotRepository extras;
    private final WeeklyScheduleService weekly;
    private final ScheduleBlockService blocks;
    private final AppointmentRepository appointments;
    private final Clock clock;
    private final FixedAppointmentReservationService fixedReservations;

    public ScheduleExtraSlotService(ScheduleExtraSlotRepository extras, WeeklyScheduleService weekly,
            ScheduleBlockService blocks, AppointmentRepository appointments, Clock clock) {
        this(extras, weekly, blocks, appointments, clock, null);
    }

    @Autowired
    public ScheduleExtraSlotService(ScheduleExtraSlotRepository extras, WeeklyScheduleService weekly,
            ScheduleBlockService blocks, AppointmentRepository appointments, Clock clock,
            FixedAppointmentReservationService fixedReservations) {
        this.extras = extras; this.weekly = weekly; this.blocks = blocks;
        this.appointments = appointments; this.clock = clock; this.fixedReservations = fixedReservations;
    }
    @Transactional(readOnly = true)
    public List<ScheduleExtraSlotResponse> list(UUID barberId, LocalDate date) {
        return weekly.getExtraSlots(barberId, date).stream().map(this::response).toList();
    }
    public ScheduleExtraSlotResponse create(UUID barberId, ScheduleExtraSlotRequest request) {
        LocalDateTime time = request.dateTime();
        if (time == null || time.getSecond() != 0 || time.getNano() != 0)
            throw new BusinessException("Informe um horário válido em horas e minutos.");
        var schedule = weekly.lockSchedule(barberId);
        LocalDateTime now = LocalDateTime.now(clock);
        if (!time.isAfter(now) || time.toLocalDate().isAfter(now.toLocalDate().plusDays(schedule.getMaxBookingDays())))
            throw new BusinessException("O horário extra deve estar no futuro e dentro da janela de agendamento.");
        var day = weekly.getSchedule(barberId, time.getDayOfWeek());
        boolean standard = day.isWorkingDay() && weekly.getSlots(barberId, time.getDayOfWeek()).contains(time.toLocalTime());
        if (standard || extras.existsByBarberScheduleBarberIdAndSlotDateTime(barberId, time))
            throw new BusinessException("Este horário já existe na agenda.");
        int duration = day.getDefaultDurationMinutes();
        assertNotOccupied(barberId, time, duration);
        blocks.validateIntervalNotBlocked(barberId, time, duration);
        if (fixedReservations != null && fixedReservations.hasConflict(
                barberId, time, time.plusMinutes(duration), null)) {
            throw new BusinessException("O horário extra conflita com uma reserva de cliente fixo.");
        }
        return response(extras.saveAndFlush(new ScheduleExtraSlotEntity(schedule, time, duration)));
    }
    public void delete(UUID barberId, UUID id) {
        weekly.lockSchedule(barberId);
        var extra = extras.findByIdAndBarberScheduleBarberId(id, barberId)
                .orElseThrow(() -> new NotFoundException("Horário extra não encontrado."));
        assertNotOccupied(barberId, extra.getSlotDateTime(), extra.getDurationMinutes());
        extras.delete(extra);
    }
    private void assertNotOccupied(UUID barberId, LocalDateTime time, int duration) {
        LocalDateTime end = time.plusMinutes(duration);
        boolean occupied = appointments.findByBarberIdAndAppointmentDateTimeBetween(barberId,
                time.minusDays(1), end).stream().anyMatch(a -> a.getStatus() != AppointmentStatus.CANCELED
                && a.getAppointmentDateTime().isBefore(end)
                && a.getAppointmentDateTime().plusMinutes(a.getReservedDurationMinutes()).isAfter(time));
        if (occupied) throw new BusinessException("Existe um agendamento neste período. Preserve o atendimento antes de ajustar o horário.");
    }
    private ScheduleExtraSlotResponse response(ScheduleExtraSlotEntity e) {
        return new ScheduleExtraSlotResponse(e.getId(), e.getSlotDateTime(), e.getCreatedAt(), e.getDurationMinutes());
    }
}
