package com.barbersaas.weeklyschedule.service;

import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.barberschedules.entity.BarberScheduleEntity;
import com.barbersaas.barberschedules.repository.BarberScheduleRepository;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.exception.NotFoundException;
import com.barbersaas.scheduleextras.entity.ScheduleExtraSlotEntity;
import com.barbersaas.scheduleextras.repository.ScheduleExtraSlotRepository;
import com.barbersaas.weeklyschedule.dto.WeeklyScheduleDayDto;
import com.barbersaas.weeklyschedule.dto.WeeklyScheduleRequest;
import com.barbersaas.weeklyschedule.dto.WeeklyScheduleResponse;
import com.barbersaas.weeklyschedule.entity.WeeklyScheduleEntity;
import com.barbersaas.weeklyschedule.entity.WeeklyScheduleSlotEntity;
import com.barbersaas.weeklyschedule.enums.WeeklyScheduleMode;
import com.barbersaas.weeklyschedule.mapper.WeeklyScheduleMapper;
import com.barbersaas.weeklyschedule.repository.WeeklyScheduleRepository;
import com.barbersaas.weeklyschedule.repository.WeeklyScheduleSlotRepository;
import com.barbersaas.fixedappointments.service.FixedAppointmentReservationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class WeeklyScheduleService {
    private final WeeklyScheduleRepository weeklyScheduleRepository;
    private final WeeklyScheduleMapper weeklyScheduleMapper;
    private final BarberScheduleRepository barberScheduleRepository;
    private final ScheduleExtraSlotRepository extraSlotRepository;
    private final WeeklyScheduleSlotRepository slotRepository;
    private final AppointmentRepository appointmentRepository;
    private final FixedAppointmentReservationService fixedReservations;

    public WeeklyScheduleService(WeeklyScheduleRepository schedules, WeeklyScheduleMapper mapper,
            BarberScheduleRepository barberSchedules, ScheduleExtraSlotRepository extras,
            WeeklyScheduleSlotRepository slots, AppointmentRepository appointments) {
        this(schedules, mapper, barberSchedules, extras, slots, appointments, null);
    }

    @Autowired
    public WeeklyScheduleService(WeeklyScheduleRepository schedules, WeeklyScheduleMapper mapper,
            BarberScheduleRepository barberSchedules, ScheduleExtraSlotRepository extras,
            WeeklyScheduleSlotRepository slots, AppointmentRepository appointments,
            FixedAppointmentReservationService fixedReservations) {
        this.weeklyScheduleRepository = schedules;
        this.weeklyScheduleMapper = mapper;
        this.barberScheduleRepository = barberSchedules;
        this.extraSlotRepository = extras;
        this.slotRepository = slots;
        this.appointmentRepository = appointments;
        this.fixedReservations = fixedReservations;
    }

    // Retained for isolated legacy unit tests that exercise only the schedule validator.
    public WeeklyScheduleService(WeeklyScheduleRepository schedules, WeeklyScheduleMapper mapper,
            BarberScheduleRepository barberSchedules, ScheduleExtraSlotRepository extras) {
        this(schedules, mapper, barberSchedules, extras, null, null);
    }

    public WeeklyScheduleResponse getWeeklySchedule(UUID barberId) {
        var barberSchedule = findBarberSchedule(barberId);
        var entities = weeklyScheduleRepository.findByBarberScheduleIdOrderByDayOfWeek(barberSchedule.getId());
        var days = entities.stream().map(entity -> {
            var dto = weeklyScheduleMapper.toDayDto(entity);
            dto.setSlots(slotRepository == null ? List.of() : slotRepository
                    .findByWeeklyScheduleIdOrderBySlotTime(entity.getId()).stream()
                    .map(WeeklyScheduleSlotEntity::getSlotTime).toList());
            return dto;
        }).toList();
        return new WeeklyScheduleResponse(days);
    }

    public WeeklyScheduleResponse updateWeeklySchedule(UUID barberId, WeeklyScheduleRequest request) {
        validateRequest(request);
        lockSchedule(barberId);
        var barberSchedule = findBarberSchedule(barberId);
        var existing = findWeeklyScheduleMap(barberSchedule.getId());
        for (var dto : request.getWeeklySchedule()) {
            var entity = existing.get(dto.getDayOfWeek());
            if (entity == null) throw new BusinessException("Agenda semanal inconsistente para o dia: " + dto.getDayOfWeek());
            var mode = dto.getConfigurationMode() == null
                    ? entity.getConfigurationMode() : dto.getConfigurationMode();
            int duration = dto.getDefaultDurationMinutes() > 0
                    ? dto.getDefaultDurationMinutes() : entity.getDefaultDurationMinutes();
            List<LocalTime> nextSlots = !dto.isWorkingDay() ? currentSlots(entity)
                    : mode == WeeklyScheduleMode.AUTO
                        ? generateAutomaticSlots(dto.getStartTime(), dto.getEndTime(), duration,
                                dto.getBreakStartTime(), dto.getBreakEndTime())
                        : dto.getSlots() == null ? currentSlots(entity) : dto.getSlots();
            validateSlots(nextSlots, duration, dto.isWorkingDay());
            ensureNoOccupiedStartRemoved(barberId, entity, nextSlots);
            if (fixedReservations != null) fixedReservations.validateWeeklyScheduleChange(barberId,
                    dto.getDayOfWeek(), dto.isWorkingDay(), nextSlots, duration,
                    dto.getBreakStartTime(), dto.getBreakEndTime());

            entity.setWorkingDay(dto.isWorkingDay());
            entity.setStartTime(dto.getStartTime());
            entity.setEndTime(dto.getEndTime());
            entity.setBreakStartTime(dto.getBreakStartTime());
            entity.setBreakEndTime(dto.getBreakEndTime());
            entity.setConfigurationMode(mode);
            entity.setDefaultDurationMinutes(duration);
            weeklyScheduleRepository.save(entity);
            replaceSlots(entity, nextSlots);
        }
        return getWeeklySchedule(barberId);
    }

    public void copyDay(UUID barberId, DayOfWeek sourceDay, List<DayOfWeek> targetDays) {
        if (sourceDay == null || targetDays == null || targetDays.isEmpty())
            throw new BusinessException("Informe o dia de origem e ao menos um destino.");
        lockSchedule(barberId);
        var schedule = findBarberSchedule(barberId);
        var days = findWeeklyScheduleMap(schedule.getId());
        var source = Optional.ofNullable(days.get(sourceDay)).orElseThrow(() -> new NotFoundException("Agenda semanal não encontrada."));
        var sourceSlots = currentSlots(source);
        for (var targetDay : new LinkedHashSet<>(targetDays)) {
            if (targetDay == sourceDay) continue;
            var target = Optional.ofNullable(days.get(targetDay)).orElseThrow(() -> new NotFoundException("Agenda semanal não encontrada."));
            ensureNoOccupiedStartRemoved(barberId, target, sourceSlots);
            if (fixedReservations != null) fixedReservations.validateWeeklyScheduleChange(barberId,
                    targetDay, target.isWorkingDay(), sourceSlots, source.getDefaultDurationMinutes(),
                    source.getBreakStartTime(), source.getBreakEndTime());
            boolean workingDay = target.isWorkingDay();
            target.setConfigurationMode(source.getConfigurationMode());
            target.setDefaultDurationMinutes(source.getDefaultDurationMinutes());
            target.setStartTime(source.getStartTime());
            target.setEndTime(source.getEndTime());
            target.setBreakStartTime(source.getBreakStartTime());
            target.setBreakEndTime(source.getBreakEndTime());
            target.setWorkingDay(workingDay);
            weeklyScheduleRepository.save(target);
            replaceSlots(target, sourceSlots);
        }
    }

    public List<LocalTime> getSlots(UUID barberId, DayOfWeek day) {
        var schedule = getSchedule(barberId, day);
        return currentSlots(schedule);
    }

    public int getDurationMinutes(UUID barberId, LocalDateTime dateTime) {
        var extra = extraSlotRepository.findByBarberScheduleBarberIdAndSlotDateTimeBetweenOrderBySlotDateTime(
                barberId, dateTime, dateTime).stream().findFirst();
        if (extra.isPresent()) return extra.get().getDurationMinutes();
        return getSchedule(barberId, dateTime.getDayOfWeek()).getDefaultDurationMinutes();
    }
    public int getReservationDurationMinutes(UUID barberId, LocalDateTime dateTime) {
        return getDurationMinutes(barberId, dateTime);
    }

    public void validateWorkingDay(UUID barberId, DayOfWeek day) {
        if (!getSchedule(barberId, day).isWorkingDay()) throw new BusinessException("Barbeiro não atende neste dia.");
    }

    public void validateWorkingHours(UUID barberId, LocalDateTime dateTime) {
        validateWorkingDay(barberId, dateTime.getDayOfWeek());
        var schedule = getSchedule(barberId, dateTime.getDayOfWeek());
        if (!currentSlots(schedule).contains(dateTime.toLocalTime()))
            throw new BusinessException("Horário fora da grade configurada.");
    }

    public WeeklyScheduleEntity getWorkingSchedule(UUID barberId, DayOfWeek day) {
        validateWorkingDay(barberId, day);
        return getSchedule(barberId, day);
    }
    public WeeklyScheduleEntity getSchedule(UUID barberId, DayOfWeek day) {
        var schedule = findBarberSchedule(barberId);
        return findWeeklyScheduleForDay(schedule.getId(), day);
    }
    public int getMaxBookingDays(UUID barberId) { return findBarberSchedule(barberId).getMaxBookingDays(); }
    public BarberScheduleEntity lockSchedule(UUID barberId) {
        return barberScheduleRepository.findByBarberIdForUpdate(barberId)
                .orElseThrow(() -> new NotFoundException("Configuração de agenda não encontrada."));
    }
    public List<ScheduleExtraSlotEntity> getExtraSlots(UUID barberId, LocalDate date) {
        return extraSlotRepository.findByBarberScheduleBarberIdAndSlotDateTimeBetweenOrderBySlotDateTime(
                barberId, date.atStartOfDay(), date.plusDays(1).atStartOfDay());
    }
    public boolean isExtraSlot(UUID barberId, LocalDateTime dateTime) {
        return extraSlotRepository.existsByBarberScheduleBarberIdAndSlotDateTime(barberId, dateTime);
    }

    public static int intervalMinutes(DayOfWeek day) { return day == DayOfWeek.MONDAY ? 40 : 30; }

    public static List<LocalTime> generateAutomaticSlots(LocalTime start, LocalTime end, int duration,
            LocalTime breakStart, LocalTime breakEnd) {
        if (start == null || end == null || !start.isBefore(end)) throw new IllegalArgumentException("O início deve ser anterior ao fim do expediente.");
        if (duration <= 0) throw new IllegalArgumentException("A duração deve ser positiva.");
        if ((breakStart == null) != (breakEnd == null)) throw new IllegalArgumentException("Informe o início e o fim do intervalo.");
        if (breakStart != null && (!breakStart.isBefore(breakEnd) || breakStart.isBefore(start) || breakEnd.isAfter(end)))
            throw new IllegalArgumentException("O intervalo deve estar dentro do expediente.");
        List<LocalTime> result = new ArrayList<>();
        if (breakStart == null) appendFittingSlots(result, start, end, duration);
        else {
            appendFittingSlots(result, start, breakStart, duration);
            appendFittingSlots(result, breakEnd, end, duration);
        }
        return List.copyOf(result);
    }
    private static void appendFittingSlots(List<LocalTime> result, LocalTime start, LocalTime end, int duration) {
        int minute = start.getHour() * 60 + start.getMinute();
        int until = end.getHour() * 60 + end.getMinute();
        while ((long) minute + duration <= until) { result.add(LocalTime.of(minute / 60, minute % 60)); minute += duration; }
    }

    public static List<LocalTime> generateFixedSlots(WeeklyScheduleEntity schedule, int intervalMinutes) {
        return generateAutomaticSlots(schedule.getStartTime(), schedule.getEndTime(), intervalMinutes,
                schedule.getBreakStartTime(), schedule.getBreakEndTime());
    }

    private void validateRequest(WeeklyScheduleRequest request) {
        if (request == null || request.getWeeklySchedule() == null || request.getWeeklySchedule().size() != 7)
            throw new BusinessException("A agenda semanal deve conter exatamente 7 dias.");
        Set<DayOfWeek> days = new HashSet<>();
        for (var dto : request.getWeeklySchedule()) {
            if (dto.getDayOfWeek() == null || !days.add(dto.getDayOfWeek())) throw new BusinessException("Existem dias da semana duplicados ou inválidos.");
            if (dto.getDefaultDurationMinutes() < 1 || dto.getDefaultDurationMinutes() > 1440)
                throw new BusinessException("A duração padrão deve estar entre 1 e 1440 minutos.");
            if (dto.isWorkingDay() && dto.getConfigurationMode() == WeeklyScheduleMode.AUTO) {
                try { generateAutomaticSlots(dto.getStartTime(), dto.getEndTime(), dto.getDefaultDurationMinutes(), dto.getBreakStartTime(), dto.getBreakEndTime()); }
                catch (IllegalArgumentException e) { throw new BusinessException(e.getMessage()); }
            }
            if (dto.isWorkingDay() && dto.getConfigurationMode() == WeeklyScheduleMode.MANUAL)
                validateSlots(dto.getSlots(), dto.getDefaultDurationMinutes(), true);
        }
    }

    private void validateSlots(List<LocalTime> slots, int duration, boolean working) {
        if (slots == null) return;
        Set<LocalTime> unique = new HashSet<>();
        for (LocalTime time : slots) {
            if (time == null || time.getSecond() != 0 || time.getNano() != 0 || !unique.add(time))
                throw new BusinessException("Os horários manuais devem ser únicos e ter precisão de minuto.");
            if (time.toSecondOfDay() / 60 + duration > 1440)
                throw new BusinessException("O intervalo manual precisa terminar no mesmo dia.");
        }
    }

    private List<LocalTime> currentSlots(WeeklyScheduleEntity schedule) {
        if (slotRepository == null) return generateFixedSlots(schedule, intervalMinutes(schedule.getDayOfWeek()));
        return slotRepository.findByWeeklyScheduleIdOrderBySlotTime(schedule.getId()).stream().map(WeeklyScheduleSlotEntity::getSlotTime).toList();
    }
    private void replaceSlots(WeeklyScheduleEntity schedule, List<LocalTime> slots) {
        if (slotRepository == null) return;
        slotRepository.deleteByWeeklyScheduleId(schedule.getId());
        slotRepository.flush();
        slotRepository.saveAll(slots.stream().map(t -> new WeeklyScheduleSlotEntity(schedule, t)).toList());
    }
    private void ensureNoOccupiedStartRemoved(UUID barberId, WeeklyScheduleEntity schedule, List<LocalTime> newSlots) {
        if (slotRepository == null || appointmentRepository == null) return;
        Set<LocalTime> next = new HashSet<>(newSlots);
        var dayAppointments = appointmentRepository.findByBarberId(barberId);
        boolean removesOccupied = dayAppointments.stream().anyMatch(a -> a.getStatus() == AppointmentStatus.SCHEDULED
                && a.getAppointmentDateTime().getDayOfWeek() == schedule.getDayOfWeek()
                && slotRepository.existsByWeeklyScheduleIdAndSlotTime(schedule.getId(), a.getAppointmentDateTime().toLocalTime())
                && !next.contains(a.getAppointmentDateTime().toLocalTime()));
        if (removesOccupied) throw new BusinessException("A alteração removeria o início de um agendamento confirmado.");
    }
    private BarberScheduleEntity findBarberSchedule(UUID barberId) {
        return barberScheduleRepository.findByBarberId(barberId).orElseThrow(() -> new NotFoundException("Configuração de agenda não encontrada."));
    }
    private WeeklyScheduleEntity findWeeklyScheduleForDay(UUID scheduleId, DayOfWeek day) {
        return weeklyScheduleRepository.findByBarberScheduleIdAndDayOfWeek(scheduleId, day)
                .orElseThrow(() -> new NotFoundException("Agenda semanal não encontrada para o dia: " + day));
    }
    private Map<DayOfWeek, WeeklyScheduleEntity> findWeeklyScheduleMap(UUID scheduleId) {
        return weeklyScheduleRepository.findByBarberScheduleIdOrderByDayOfWeek(scheduleId).stream()
                .collect(Collectors.toMap(WeeklyScheduleEntity::getDayOfWeek, e -> e));
    }
}
