package com.barbersaas.scheduleblock.service;

import com.barbersaas.barberschedules.entity.BarberScheduleEntity;
import com.barbersaas.barberschedules.repository.BarberScheduleRepository;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.exception.NotFoundException;
import com.barbersaas.scheduleblock.dto.CreateScheduleBlockRequest;
import com.barbersaas.scheduleblock.dto.ScheduleBlockResponse;
import com.barbersaas.scheduleblock.dto.UpdateScheduleBlockRequest;
import com.barbersaas.scheduleblock.entity.ScheduleBlockEntity;
import com.barbersaas.scheduleblock.enums.ScheduleBlockOrigin;
import com.barbersaas.scheduleextras.entity.ScheduleExtraSlotEntity;
import com.barbersaas.scheduleextras.repository.ScheduleExtraSlotRepository;
import com.barbersaas.scheduleblock.dto.DateAdjustmentItem;
import com.barbersaas.scheduleblock.dto.DateAdjustmentPreviewResponse;
import com.barbersaas.scheduleblock.dto.RevertDateAdjustmentsRequest;
import org.springframework.beans.factory.annotation.Autowired;
import com.barbersaas.scheduleblock.mapper.ScheduleBlockMapper;
import com.barbersaas.scheduleblock.repository.ScheduleBlockRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.weeklyschedule.service.WeeklyScheduleService;
import com.barbersaas.fixedappointments.service.FixedAppointmentReservationService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional
public class ScheduleBlockService {

    private final ScheduleBlockRepository scheduleBlockRepository;
    private final BarberScheduleRepository barberScheduleRepository;
    private final ScheduleBlockMapper scheduleBlockMapper;
    private final AppointmentRepository appointmentRepository;
    private final ScheduleExtraSlotRepository extraSlots;
    private final FixedAppointmentReservationService fixedReservations;

    public ScheduleBlockService(
            ScheduleBlockRepository scheduleBlockRepository,
            BarberScheduleRepository barberScheduleRepository,
            ScheduleBlockMapper scheduleBlockMapper,
            AppointmentRepository appointmentRepository,
            ScheduleExtraSlotRepository extraSlots) {
        this(scheduleBlockRepository, barberScheduleRepository, scheduleBlockMapper,
                appointmentRepository, extraSlots, null);
    }

    @Autowired
    public ScheduleBlockService(
            ScheduleBlockRepository scheduleBlockRepository,
            BarberScheduleRepository barberScheduleRepository,
            ScheduleBlockMapper scheduleBlockMapper,
            AppointmentRepository appointmentRepository,
            ScheduleExtraSlotRepository extraSlots,
            FixedAppointmentReservationService fixedReservations) {
        this.scheduleBlockRepository = scheduleBlockRepository;
        this.barberScheduleRepository = barberScheduleRepository;
        this.scheduleBlockMapper = scheduleBlockMapper;
        this.appointmentRepository = appointmentRepository;
        this.extraSlots = extraSlots;
        this.fixedReservations = fixedReservations;
    }

    public ScheduleBlockService(ScheduleBlockRepository blocks, BarberScheduleRepository schedules,
            ScheduleBlockMapper mapper, AppointmentRepository appointments) {
        this(blocks, schedules, mapper, appointments, null);
    }

    private BarberScheduleEntity findBarberSchedule(UUID barberId) {
        return barberScheduleRepository.findByBarberId(barberId)
                .orElseThrow(() -> new NotFoundException("Agenda do barbeiro não encontrada."));
    }

    private ScheduleBlockEntity findScheduleBlock(UUID scheduleBlockId, BarberScheduleEntity barberSchedule) {
        return scheduleBlockRepository
                .findByIdAndBarberSchedule(scheduleBlockId, barberSchedule)
                .orElseThrow(() -> new NotFoundException("Bloqueio de agenda não encontrado."));
    }

    public void validateNotBlocked(UUID barberId, LocalDateTime appointmentDateTime) {
        BarberScheduleEntity barberSchedule = findBarberSchedule(barberId);
        
        boolean isBlocked = scheduleBlockRepository.existsByBarberScheduleAndStartDateTimeLessThanEqualAndEndDateTimeGreaterThan(
            barberSchedule,
            appointmentDateTime,
            appointmentDateTime
        );
        
        if (isBlocked) {
            throw new BusinessException("Horário bloqueado.");
        }
    }



    public void validateIntervalNotBlocked(
            UUID barberId,
            LocalDateTime startDateTime,
            int durationMinutes) {

        BarberScheduleEntity barberSchedule =
                findBarberSchedule(barberId);

        LocalDateTime endDateTime =
                startDateTime.plusMinutes(durationMinutes);

        boolean isBlocked =
                scheduleBlockRepository
                        .existsByBarberScheduleAndStartDateTimeLessThanAndEndDateTimeGreaterThan(
                                barberSchedule,
                                endDateTime,
                                startDateTime
                        );

        if (isBlocked) {
            throw new BusinessException(
                    "O horário do serviço está bloqueado."
            );
        }
    }

    public List<ScheduleBlockEntity> findBlocksByDate(UUID barberId, LocalDate date) {
        BarberScheduleEntity barberSchedule = findBarberSchedule(barberId);
        LocalDateTime startOfDay = date.atStartOfDay();

        
        return scheduleBlockRepository.findByBarberScheduleAndStartDateTimeLessThanAndEndDateTimeGreaterThan(
                barberSchedule, date.plusDays(2).atStartOfDay(), startOfDay);
    }

    public ScheduleBlockResponse create(UUID barberId, CreateScheduleBlockRequest request) {
        validateRange(request.getStartDateTime(), request.getEndDateTime());
        BarberScheduleEntity barberSchedule = lockSchedule(barberId);
        validateNoAppointment(barberId, request.getStartDateTime(), request.getEndDateTime());
        validateNoFixedReservation(barberId, request.getStartDateTime(), request.getEndDateTime());
        
        ScheduleBlockEntity entity = scheduleBlockMapper.toEntity(request, barberSchedule);
        ScheduleBlockEntity savedEntity = scheduleBlockRepository.save(entity);
        
        return scheduleBlockMapper.toResponse(savedEntity);
    }

    public ScheduleBlockResponse createDateAdjustment(UUID barberId, CreateScheduleBlockRequest request) {
        validateRange(request.getStartDateTime(), request.getEndDateTime());
        if (!request.getStartDateTime().toLocalDate().equals(request.getEndDateTime().minusNanos(1).toLocalDate()))
            throw new BusinessException("O ajuste deve ficar dentro de uma única data.");
        BarberScheduleEntity schedule = lockSchedule(barberId);
        validateNoAppointment(barberId, request.getStartDateTime(), request.getEndDateTime());
        ScheduleBlockEntity block = scheduleBlockMapper.toEntity(request, schedule);
        validateNoFixedReservation(barberId, request.getStartDateTime(), request.getEndDateTime());
        block.setOrigin(ScheduleBlockOrigin.DATE_ADJUSTMENT);
        return scheduleBlockMapper.toResponse(scheduleBlockRepository.save(block));
    }

    public ScheduleBlockResponse closeDay(UUID barberId, LocalDate date) {
        BarberScheduleEntity schedule = lockSchedule(barberId);
        LocalDateTime start = date.atStartOfDay();
        LocalDateTime end = date.plusDays(1).atStartOfDay();
        validateNoFixedReservation(barberId, start, end);
        boolean exists = scheduleBlockRepository.findByBarberSchedule(schedule).stream()
                .anyMatch(b -> b.getOrigin() == ScheduleBlockOrigin.DATE_ADJUSTMENT
                        && b.getStartDateTime().equals(start) && b.getEndDateTime().equals(end));
        if (exists) throw new BusinessException("Este dia já está fechado por um ajuste específico.");
        ScheduleBlockEntity block = new ScheduleBlockEntity(schedule, start, end, "Dia fechado por ajuste de data");
        block.setOrigin(ScheduleBlockOrigin.DATE_ADJUSTMENT);
        return scheduleBlockMapper.toResponse(scheduleBlockRepository.save(block));
    }

    @Transactional(readOnly = true)
    public DateAdjustmentPreviewResponse previewDateAdjustments(UUID barberId, LocalDate date) {
        BarberScheduleEntity schedule = findBarberSchedule(barberId);
        LocalDateTime start = date.atStartOfDay();
        LocalDateTime end = date.plusDays(1).atStartOfDay();
        List<ScheduleExtraSlotEntity> extras = extraSlots == null ? List.of()
                : extraSlots.findByBarberScheduleBarberIdAndSlotDateTimeBetweenOrderBySlotDateTime(barberId, start, end)
                    .stream().filter(e -> e.getSlotDateTime().toLocalDate().equals(date)).toList();
        List<ScheduleBlockEntity> blocks = scheduleBlockRepository.findByBarberSchedule(schedule);
        List<ScheduleBlockEntity> removable = blocks.stream().filter(b -> b.getOrigin() == ScheduleBlockOrigin.DATE_ADJUSTMENT
                && !b.getStartDateTime().isBefore(start) && !b.getEndDateTime().isAfter(end)).toList();
        List<ScheduleBlockEntity> preserved = blocks.stream().filter(b -> !removable.contains(b)).toList();
        List<AppointmentEntity> scheduledAppointments =
                appointmentRepository.findByBarberIdAndAppointmentDateTimeBetween(barberId, start.minusDays(1), end)
                        .stream().filter(a -> a.getStatus() == AppointmentStatus.SCHEDULED).toList();
        List<DateAdjustmentItem> removableExtras = extras.stream()
                .filter(extra -> !overlapsAppointment(extra, scheduledAppointments))
                .map(this::toExtraItem).toList();
        List<DateAdjustmentItem> preservedExtras = extras.stream()
                .filter(extra -> overlapsAppointment(extra, scheduledAppointments))
                .map(extra -> {
                    DateAdjustmentItem item = toExtraItem(extra);
                    return new DateAdjustmentItem(item.id(), item.startDateTime(), item.endDateTime(),
                            item.description() + " · atendimento confirmado; será preservado");
                }).toList();
        int scheduled = (int) scheduledAppointments.stream()
                .filter(a -> a.getAppointmentDateTime().toLocalDate().equals(date)).count();
        return new DateAdjustmentPreviewResponse(date,
                removableExtras, preservedExtras,
                removable.stream().map(b -> new DateAdjustmentItem(b.getId(), b.getStartDateTime(), b.getEndDateTime(), b.getReason())).toList(),
                preserved.stream().map(b -> new DateAdjustmentItem(b.getId(), b.getStartDateTime(), b.getEndDateTime(),
                        b.getReason() == null ? "Bloqueio geral preservado" : b.getReason())).toList(), scheduled);
    }

    private DateAdjustmentItem toExtraItem(ScheduleExtraSlotEntity extra) {
        return new DateAdjustmentItem(extra.getId(), extra.getSlotDateTime(),
                extra.getSlotDateTime().plusMinutes(extra.getDurationMinutes()),
                "Horário extra " + extra.getSlotDateTime().toLocalTime());
    }

    private boolean overlapsAppointment(ScheduleExtraSlotEntity extra, List<AppointmentEntity> appointments) {
        LocalDateTime intervalStart = extra.getSlotDateTime();
        LocalDateTime intervalEnd = intervalStart.plusMinutes(extra.getDurationMinutes());
        return appointments.stream().anyMatch(appointment -> appointment.getAppointmentDateTime().isBefore(intervalEnd)
                && appointment.getAppointmentDateTime().plusMinutes(appointment.getReservedDurationMinutes()).isAfter(intervalStart));
    }

    public void revertDateAdjustments(UUID barberId, LocalDate date, RevertDateAdjustmentsRequest request) {
        lockSchedule(barberId);
        DateAdjustmentPreviewResponse preview = previewDateAdjustments(barberId, date);
        Set<UUID> expectedExtras = preview.removableExtras().stream().map(DateAdjustmentItem::id).collect(Collectors.toSet());
        Set<UUID> expectedBlocks = preview.removableDateBlocks().stream().map(DateAdjustmentItem::id).collect(Collectors.toSet());
        Set<UUID> submittedExtras = request == null || request.extraIds() == null ? Set.of() : new java.util.HashSet<>(request.extraIds());
        Set<UUID> submittedBlocks = request == null || request.blockIds() == null ? Set.of() : new java.util.HashSet<>(request.blockIds());
        if (!expectedExtras.equals(submittedExtras) || !expectedBlocks.equals(submittedBlocks))
            throw new BusinessException("Os ajustes mudaram desde a prévia. Atualize e confirme novamente.");
        for (var item : preview.removableExtras()) {
            var intervalStart = item.startDateTime();
            var intervalEnd = item.endDateTime();
            boolean occupied = appointmentRepository.findByBarberIdAndAppointmentDateTimeBetween(
                    barberId, intervalStart.minusDays(1), intervalEnd).stream()
                    .anyMatch(a -> a.getStatus() == AppointmentStatus.SCHEDULED
                            && a.getAppointmentDateTime().isBefore(intervalEnd)
                            && a.getAppointmentDateTime().plusMinutes(a.getReservedDurationMinutes()).isAfter(intervalStart));
            if (occupied) throw new BusinessException("Um horário extra possui atendimento confirmado e não pode ser removido.");
        }
        if (extraSlots != null) submittedExtras.forEach(extraSlots::deleteById);
        submittedBlocks.forEach(scheduleBlockRepository::deleteById);
    }

    public List<ScheduleBlockResponse> findAll(UUID barberId) {
        BarberScheduleEntity barberSchedule = findBarberSchedule(barberId);
        
        List<ScheduleBlockEntity> scheduleBlocks = scheduleBlockRepository.findByBarberSchedule(barberSchedule);
        
        return scheduleBlocks.stream()
                .map(scheduleBlockMapper::toResponse)
                .collect(Collectors.toList());
    }

    public ScheduleBlockResponse findById(UUID barberId, UUID scheduleBlockId) {
        BarberScheduleEntity barberSchedule = findBarberSchedule(barberId);
        ScheduleBlockEntity scheduleBlock = findScheduleBlock(scheduleBlockId, barberSchedule);
        
        return scheduleBlockMapper.toResponse(scheduleBlock);
    }

    public ScheduleBlockResponse update(UUID barberId, UUID scheduleBlockId, UpdateScheduleBlockRequest request) {
        validateRange(request.getStartDateTime(), request.getEndDateTime());
        BarberScheduleEntity barberSchedule = lockSchedule(barberId);
        validateNoAppointment(barberId, request.getStartDateTime(), request.getEndDateTime());
        validateNoFixedReservation(barberId, request.getStartDateTime(), request.getEndDateTime());
        ScheduleBlockEntity scheduleBlock = findScheduleBlock(scheduleBlockId, barberSchedule);
        
        scheduleBlockMapper.updateEntity(scheduleBlock, request);
        ScheduleBlockEntity savedEntity = scheduleBlockRepository.save(scheduleBlock);
        
        return scheduleBlockMapper.toResponse(savedEntity);
    }

    public void delete(UUID barberId, UUID scheduleBlockId) {
        BarberScheduleEntity barberSchedule = lockSchedule(barberId);
        ScheduleBlockEntity scheduleBlock = findScheduleBlock(scheduleBlockId, barberSchedule);
        
        scheduleBlockRepository.delete(scheduleBlock);
    }
    private BarberScheduleEntity lockSchedule(UUID barberId) {
        return barberScheduleRepository.findByBarberIdForUpdate(barberId)
                .orElseThrow(() -> new NotFoundException("Agenda do barbeiro não encontrada."));
    }
    private void validateRange(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null || !end.isAfter(start))
            throw new BusinessException("O fim do bloqueio deve ser posterior ao início.");
    }
    private void validateNoAppointment(UUID barberId, LocalDateTime start, LocalDateTime end) {
        boolean conflict = appointmentRepository.findByBarberIdAndAppointmentDateTimeBetween(
                barberId, start.minusDays(1), end).stream()
                .anyMatch(a -> a.getStatus() != AppointmentStatus.CANCELED
                        && a.getAppointmentDateTime().isBefore(end)
                        && a.getAppointmentDateTime().plusMinutes(a.getReservedDurationMinutes()).isAfter(start));
        if (conflict) throw new BusinessException("Existe um agendamento neste período. O bloqueio não foi criado.");
    }

    private void validateNoFixedReservation(UUID barberId, LocalDateTime start, LocalDateTime end) {
        if (fixedReservations != null && fixedReservations.hasConflict(barberId, start, end, null)) {
            throw new BusinessException("O bloqueio conflita com uma reserva de cliente fixo.");
        }
    }

}
