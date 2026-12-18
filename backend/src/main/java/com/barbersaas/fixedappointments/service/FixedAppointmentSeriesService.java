package com.barbersaas.fixedappointments.service;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.appointments.service.AppointmentService;
import com.barbersaas.barbers.entity.BarberEntity;
import com.barbersaas.barbers.repository.BarberRepository;
import com.barbersaas.barberschedules.entity.BarberScheduleEntity;
import com.barbersaas.barberschedules.repository.BarberScheduleRepository;
import com.barbersaas.customers.entity.CustomerEntity;
import com.barbersaas.customers.repository.CustomerRepository;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.exception.NotFoundException;
import com.barbersaas.fixedappointments.dto.FixedAppointmentActionRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentOverrideRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentOccurrenceResolution;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesEditRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesConfirmRequest;
import com.barbersaas.fixedappointments.dto.FixedAppointmentPreviewResponse;
import com.barbersaas.fixedappointments.dto.FixedAppointmentSeriesResponse;
import com.barbersaas.fixedappointments.entity.FixedAppointmentActiveWindowEntity;
import com.barbersaas.fixedappointments.entity.FixedAppointmentOccurrenceExceptionEntity;
import com.barbersaas.fixedappointments.entity.FixedAppointmentSeriesEntity;
import com.barbersaas.fixedappointments.entity.FixedAppointmentSeriesServiceEntity;
import com.barbersaas.fixedappointments.model.FixedAppointmentExceptionType;
import com.barbersaas.fixedappointments.model.FixedAppointmentPattern;
import com.barbersaas.fixedappointments.model.FixedAppointmentRecurrence;
import com.barbersaas.fixedappointments.model.FixedAppointmentSeriesStatus;
import com.barbersaas.fixedappointments.model.FixedAppointmentWeekdayOrdinal;
import com.barbersaas.fixedappointments.repository.FixedAppointmentActiveWindowRepository;
import com.barbersaas.fixedappointments.repository.FixedAppointmentOccurrenceExceptionRepository;
import com.barbersaas.fixedappointments.repository.FixedAppointmentSeriesRepository;
import com.barbersaas.fixedappointments.repository.FixedAppointmentSeriesServiceRepository;
import com.barbersaas.scheduleblock.entity.ScheduleBlockEntity;
import com.barbersaas.scheduleblock.repository.ScheduleBlockRepository;
import com.barbersaas.scheduleextras.entity.ScheduleExtraSlotEntity;
import com.barbersaas.scheduleextras.repository.ScheduleExtraSlotRepository;
import com.barbersaas.services.entity.ServiceEntity;
import com.barbersaas.services.repository.ServiceRepository;
import com.barbersaas.weeklyschedule.entity.WeeklyScheduleEntity;
import com.barbersaas.weeklyschedule.entity.WeeklyScheduleSlotEntity;
import com.barbersaas.weeklyschedule.repository.WeeklyScheduleRepository;
import com.barbersaas.weeklyschedule.repository.WeeklyScheduleSlotRepository;
import com.barbersaas.weeklyschedule.service.WeeklyScheduleService;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
@Transactional
public class FixedAppointmentSeriesService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");

    private record ValidatedRuleRange(LocalDate from, LocalDate through) {
        private boolean contains(LocalDate date) {
            return !date.isBefore(from) && !date.isAfter(through);
        }
    }

    private final FixedAppointmentSeriesRepository seriesRepository;
    private final FixedAppointmentSeriesServiceRepository seriesServices;
    private final FixedAppointmentActiveWindowRepository activeWindows;
    private final FixedAppointmentOccurrenceExceptionRepository exceptions;
    private final BarberRepository barbers;
    private final CustomerRepository customers;
    private final ServiceRepository services;
    private final AppointmentRepository appointments;
    private final AppointmentService appointmentService;
    private final WeeklyScheduleService weekly;
    private final BarberScheduleRepository barberSchedules;
    private final WeeklyScheduleRepository weeklySchedules;
    private final WeeklyScheduleSlotRepository weeklyScheduleSlots;
    private final ScheduleBlockRepository scheduleBlocks;
    private final ScheduleExtraSlotRepository scheduleExtraSlots;
    private final FixedAppointmentOccurrenceCalculator calculator;
    private final FixedAppointmentReservationService reservations;
    private final FixedAppointmentPatternConflictDetector patternConflictDetector =
            new FixedAppointmentPatternConflictDetector();
    private final FixedAppointmentScheduleConflictDetector scheduleConflictDetector =
            new FixedAppointmentScheduleConflictDetector();
    private final Clock clock;
    private final JdbcTemplate jdbc;

    public FixedAppointmentSeriesService(
            FixedAppointmentSeriesRepository seriesRepository,
            FixedAppointmentSeriesServiceRepository seriesServices,
            FixedAppointmentActiveWindowRepository activeWindows,
            FixedAppointmentOccurrenceExceptionRepository exceptions,
            BarberRepository barbers,
            CustomerRepository customers,
            ServiceRepository services,
            AppointmentRepository appointments,
            AppointmentService appointmentService,
            WeeklyScheduleService weekly,
            BarberScheduleRepository barberSchedules,
            WeeklyScheduleRepository weeklySchedules,
            WeeklyScheduleSlotRepository weeklyScheduleSlots,
            ScheduleBlockRepository scheduleBlocks,
            ScheduleExtraSlotRepository scheduleExtraSlots,
            FixedAppointmentOccurrenceCalculator calculator,
            FixedAppointmentReservationService reservations,
            Clock clock,
            JdbcTemplate jdbc) {
        this.seriesRepository = seriesRepository;
        this.seriesServices = seriesServices;
        this.activeWindows = activeWindows;
        this.exceptions = exceptions;
        this.barbers = barbers;
        this.customers = customers;
        this.services = services;
        this.appointments = appointments;
        this.appointmentService = appointmentService;
        this.weekly = weekly;
        this.barberSchedules = barberSchedules;
        this.weeklySchedules = weeklySchedules;
        this.weeklyScheduleSlots = weeklyScheduleSlots;
        this.scheduleBlocks = scheduleBlocks;
        this.scheduleExtraSlots = scheduleExtraSlots;
        this.calculator = calculator;
        this.reservations = reservations;
        this.clock = clock;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<FixedAppointmentSeriesResponse> list(UUID barbershopId) {
        return seriesRepository.findByBarbershopIdOrderByCreatedAtDesc(barbershopId)
                .stream().map(this::response).toList();
    }

    @Transactional(readOnly = true)
    public FixedAppointmentSeriesResponse get(UUID barbershopId, UUID seriesId) {
        return response(findSeries(barbershopId, seriesId));
    }

    public FixedAppointmentSeriesResponse create(UUID barbershopId, FixedAppointmentSeriesRequest request) {
        if (request == null || request.serviceIds() == null || request.serviceIds().isEmpty()) {
            throw new BusinessException("Selecione ao menos um serviço.");
        }
        BarberEntity barber = barbers.findByIdAndBarbershopId(request.barberId(), barbershopId)
                .orElseThrow(() -> new NotFoundException("Barbeiro não encontrado."));
        weekly.lockSchedule(barber.getId());
        CustomerEntity customer = resolveCustomer(barber, request.customerName(), request.customerPhone());
        List<ServiceEntity> selectedServices = resolveServices(barbershopId, request.serviceIds());
        FixedAppointmentPattern pattern = pattern(request.recurrence(), request.dayOfWeek(),
                request.dayOfMonth(), request.weekdayOrdinal(), request.appointmentTime(), request.startDate(), request.endDate());
        if (pattern.startDate().isBefore(LocalDate.now(clock.withZone(BUSINESS_ZONE)))) {
            throw new BusinessException("A série deve começar hoje ou em uma data futura.");
        }
        Map<LocalDate, FixedAppointmentOccurrenceResolution> resolutionMap = resolutions(pattern, request.resolutions());
        validateRuleAgainstCurrentSchedule(barber.getId(), pattern, null, resolutionMap);

        FixedAppointmentSeriesEntity entity = new FixedAppointmentSeriesEntity();
        entity.setBarbershop(barber.getBarbershop());
        entity.setBarber(barber);
        entity.setCustomer(customer);
        applyPattern(entity, pattern);
        entity.setStatus(FixedAppointmentSeriesStatus.ACTIVE);
        entity.setRevision(1L);
        LocalDateTime now = now();
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity = seriesRepository.saveAndFlush(entity);
        for (ServiceEntity service : selectedServices) {
            seriesServices.save(new FixedAppointmentSeriesServiceEntity(entity, service));
        }
        FixedAppointmentActiveWindowEntity window = new FixedAppointmentActiveWindowEntity();
        window.setSeries(entity);
        window.setStartsOn(pattern.startDate());
        window.setEndsOn(pattern.endDate());
        window.setCreatedAt(now);
        activeWindows.save(window);

        for (FixedAppointmentOccurrenceResolution resolution : resolutionMap.values()) {
            FixedAppointmentOccurrenceExceptionEntity exception = new FixedAppointmentOccurrenceExceptionEntity();
            exception.setSeries(entity);
            exception.setOriginalOccurrenceDate(resolution.originalDate());
            exception.setExceptionType(resolution.type());
            exception.setReplacementDateTime(resolution.replacementDateTime());
            exception.setCreatedAt(now);
            exception.setUpdatedAt(now);
            exceptions.save(exception);
        }

        materializeAfterRuleValidation(entity, pattern);
        return response(entity);
    }

    public FixedAppointmentSeriesResponse pause(UUID barbershopId, UUID seriesId, FixedAppointmentActionRequest request) {
        FixedAppointmentSeriesEntity series = lockSeries(barbershopId, seriesId);
        LocalDate effectiveFrom = requireEffectiveDate(request);
        if (series.getStatus() != FixedAppointmentSeriesStatus.ACTIVE) {
            throw new BusinessException("Somente uma série ativa pode ser pausada.");
        }
        closeWindowsFrom(series, effectiveFrom);
        series.setStatus(FixedAppointmentSeriesStatus.PAUSED);
        touch(series);
        return response(seriesRepository.save(series));
    }

    public FixedAppointmentSeriesResponse resume(UUID barbershopId, UUID seriesId, FixedAppointmentActionRequest request) {
        FixedAppointmentSeriesEntity series = lockSeries(barbershopId, seriesId);
        LocalDate effectiveFrom = requireEffectiveDate(request);
        if (series.getStatus() != FixedAppointmentSeriesStatus.PAUSED) {
            throw new BusinessException("Somente uma série pausada pode ser reativada.");
        }
        if (series.getEndDate() != null && effectiveFrom.isAfter(series.getEndDate())) {
            throw new BusinessException("A data de retomada está depois do término da série.");
        }
        LocalDate finalDate = series.getEndDate();
        FixedAppointmentPattern nextPattern = pattern(series.getRecurrence(), series.getDayOfWeek(),
                series.getDayOfMonth(), series.getWeekdayOrdinal(), series.getAppointmentTime(), effectiveFrom, finalDate);
        Set<UUID> preservedAppointments = appointments
                .findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDateGreaterThanEqualOrderByFixedOriginalOccurrenceDateAsc(
                        seriesId, effectiveFrom).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED)
                .map(AppointmentEntity::getId)
                .collect(java.util.stream.Collectors.toSet());
        Map<LocalDate, FixedAppointmentOccurrenceResolution> existingResolutions = exceptions
                .findBySeriesId(seriesId).stream()
                .filter(item -> !item.getOriginalOccurrenceDate().isBefore(effectiveFrom))
                .collect(java.util.stream.Collectors.toMap(
                        FixedAppointmentOccurrenceExceptionEntity::getOriginalOccurrenceDate,
                        item -> new FixedAppointmentOccurrenceResolution(item.getOriginalOccurrenceDate(),
                                item.getExceptionType(), item.getReplacementDateTime())));
        validateRuleAgainstCurrentSchedule(series.getBarber().getId(), nextPattern, series.getId(),
                existingResolutions, preservedAppointments);
        FixedAppointmentActiveWindowEntity window = new FixedAppointmentActiveWindowEntity();
        window.setSeries(series);
        window.setStartsOn(effectiveFrom);
        window.setEndsOn(finalDate);
        window.setCreatedAt(now());
        activeWindows.save(window);
        series.setStatus(FixedAppointmentSeriesStatus.ACTIVE);
        touch(series);
        series = seriesRepository.save(series);
        materializeAfterRuleValidation(series, nextPattern);
        return response(series);
    }

    public FixedAppointmentSeriesResponse end(UUID barbershopId, UUID seriesId, FixedAppointmentActionRequest request) {
        FixedAppointmentSeriesEntity series = lockSeries(barbershopId, seriesId);
        LocalDate effectiveFrom = requireEffectiveDate(request);
        if (series.getStatus() == FixedAppointmentSeriesStatus.ENDED) {
            throw new BusinessException("Esta série já foi encerrada.");
        }
        closeWindowsFrom(series, effectiveFrom);
        series.setStatus(FixedAppointmentSeriesStatus.ENDED);
        touch(series);
        return response(seriesRepository.save(series));
    }

    public void skipOccurrence(UUID barbershopId, UUID seriesId, LocalDate originalDate) {
        FixedAppointmentSeriesEntity series = lockSeries(barbershopId, seriesId);
        if (!isRuleOccurrence(series, originalDate)) {
            throw new NotFoundException("Ocorrência fixa não encontrada.");
        }
        AppointmentEntity appointment = appointments
                .findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(seriesId, originalDate).orElse(null);
        if (appointment != null && appointment.getStatus() == AppointmentStatus.SCHEDULED) {
            appointmentService.delete(series.getBarber().getId(), appointment.getId());
        }
        FixedAppointmentOccurrenceExceptionEntity exception = exception(series, originalDate);
        exception.setExceptionType(FixedAppointmentExceptionType.SKIPPED);
        exception.setReplacementDateTime(null);
        if (appointment != null) exception.setAppointment(appointment);
        exception.setUpdatedAt(now());
        exceptions.save(exception);
    }

    public FixedAppointmentSeriesResponse overrideOccurrence(UUID barbershopId, UUID seriesId,
                                                               LocalDate originalDate,
                                                               FixedAppointmentOverrideRequest request) {
        FixedAppointmentSeriesEntity series = lockSeries(barbershopId, seriesId);
        if (series.getStatus() != FixedAppointmentSeriesStatus.ACTIVE || !isRuleOccurrence(series, originalDate)) {
            throw new NotFoundException("Ocorrência fixa não encontrada.");
        }
        if (request == null || request.replacementDateTime() == null
                || !request.replacementDateTime().isAfter(now())) {
            throw new BusinessException("Informe uma nova data e horário futuro.");
        }
        FixedAppointmentOccurrenceExceptionEntity exception = exception(series, originalDate);
        AppointmentEntity appointment = appointments
                .findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(seriesId, originalDate).orElse(null);
        if (appointment != null && appointment.getStatus() != AppointmentStatus.SCHEDULED) {
            throw new BusinessException("Uma ocorrência já cancelada não pode ser reativada por uma alteração de horário.");
        }
        LocalDateTime releasedDateTime = appointment != null
                ? appointment.getAppointmentDateTime()
                : isActiveDate(series, originalDate)
                    && exception.getExceptionType() != FixedAppointmentExceptionType.SKIPPED
                    ? exception.getExceptionType() == FixedAppointmentExceptionType.OVERRIDE
                        ? exception.getReplacementDateTime() : originalDate.atTime(series.getAppointmentTime())
                    : null;
        exception.setExceptionType(FixedAppointmentExceptionType.OVERRIDE);
        exception.setReplacementDateTime(request.replacementDateTime());
        FixedAppointmentPattern oneOccurrence = pattern(series.getRecurrence(), series.getDayOfWeek(),
                series.getDayOfMonth(), series.getWeekdayOrdinal(), series.getAppointmentTime(), originalDate, originalDate);
        Set<UUID> ignoredAppointments = appointment == null ? Set.of() : Set.of(appointment.getId());
        validateRuleAgainstCurrentSchedule(series.getBarber().getId(), oneOccurrence, seriesId,
                Map.of(originalDate, new FixedAppointmentOccurrenceResolution(originalDate,
                        FixedAppointmentExceptionType.OVERRIDE, request.replacementDateTime())), ignoredAppointments);
        if (appointment != null && appointment.getStatus() == AppointmentStatus.SCHEDULED) {
            appointmentService.moveFixedOccurrence(series.getBarber().getId(), appointment.getId(),
                    seriesId, originalDate, request.replacementDateTime());
            exception.setAppointment(appointment);
        }
        exception.setUpdatedAt(now());
        exceptions.save(exception);
        if (releasedDateTime != null && !releasedDateTime.equals(request.replacementDateTime())) {
            appointmentService.publishAvailableSlotIfFree(series.getBarber().getId(), releasedDateTime);
        }
        return response(series);
    }

    public FixedAppointmentPreviewResponse previewEdit(UUID barbershopId, UUID seriesId,
                                                        FixedAppointmentSeriesEditRequest request) {
        FixedAppointmentSeriesEntity series = lockSeries(barbershopId, seriesId);
        return buildEditPreview(series, request);
    }

    public FixedAppointmentSeriesResponse confirmEdit(UUID barbershopId, UUID seriesId,
                                                       FixedAppointmentSeriesConfirmRequest request) {
        if (request == null || request.edit() == null || request.previewToken() == null) {
            throw new BusinessException("Atualize a prévia antes de confirmar as alterações.");
        }
        FixedAppointmentSeriesEntity series = lockSeries(barbershopId, seriesId);
        FixedAppointmentPreviewResponse preview = buildEditPreview(series, request.edit());
        if (!MessageDigest.isEqual(preview.previewToken().getBytes(StandardCharsets.UTF_8),
                request.previewToken().getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException("A série ou a agenda mudou desde a prévia. Atualize e confirme novamente.");
        }

        Set<UUID> expectedDetached = preview.appointments().stream()
                .filter(change -> change.proposedDateTime() == null)
                .map(FixedAppointmentPreviewResponse.AppointmentChange::appointmentId)
                .collect(java.util.stream.Collectors.toSet());
        Set<UUID> requestedDetached = request.detachAppointmentIds() == null ? Set.of()
                : new HashSet<>(request.detachAppointmentIds());
        if (!expectedDetached.equals(requestedDetached)) {
            throw new BusinessException("Confirme explicitamente quais agendamentos sem correspondência devem permanecer como reservas independentes.");
        }

        UUID barberId = series.getBarber().getId();
        LocalDate effectiveFrom = request.edit().effectiveFrom();
        List<AppointmentEntity> scheduled = appointments
                .findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDateGreaterThanEqualOrderByFixedOriginalOccurrenceDateAsc(
                        seriesId, effectiveFrom).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).toList();
        Map<UUID, AppointmentEntity> byId = new HashMap<>();
        scheduled.forEach(item -> byId.put(item.getId(), item));
        for (UUID id : expectedDetached) {
            AppointmentEntity item = byId.get(id);
            appointmentService.detachFixedOccurrence(barberId, id, seriesId, item.getFixedOriginalOccurrenceDate());
        }

        List<FixedAppointmentPreviewResponse.AppointmentChange> moving = preview.appointments().stream()
                .filter(change -> change.proposedDateTime() != null).toList();
        for (var change : moving) {
            AppointmentEntity item = byId.get(change.appointmentId());
            appointmentService.clearFixedOccurrenceIdentity(barberId, item.getId(), seriesId,
                    item.getFixedOriginalOccurrenceDate());
        }

        FixedAppointmentPattern nextPattern = pattern(request.edit().recurrence(), request.edit().dayOfWeek(),
                request.edit().dayOfMonth(), request.edit().weekdayOrdinal(), request.edit().appointmentTime(), effectiveFrom, request.edit().endDate());
        List<ServiceEntity> nextServices = resolveServices(barbershopId, request.edit().serviceIds());
        for (var change : moving) {
            appointmentService.moveDetachedFixedOccurrenceAfterSeriesValidation(barberId, change.appointmentId(), seriesId,
                    change.proposedDateTime().toLocalDate(), change.proposedDateTime(),
                    request.edit().serviceIds());
        }

        String previousRule = ruleJson(series, seriesServices.findByIdSeriesId(seriesId).stream()
                .map(item -> item.getService().getId()).toList());
        replaceWindowsFrom(series, effectiveFrom, request.edit().endDate());

        applyPattern(series, nextPattern);
        seriesServices.deleteBySeriesId(seriesId);
        seriesServices.flush();
        for (ServiceEntity service : nextServices) {
            seriesServices.save(new FixedAppointmentSeriesServiceEntity(series, service));
        }
        touch(series);
        seriesRepository.saveAndFlush(series);
        String nextRule = ruleJson(series, request.edit().serviceIds());
        jdbc.update("""
                INSERT INTO fixed_appointment_series_rule_history
                    (id, series_id, revision, effective_from, previous_rule, next_rule, changed_at)
                VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?)
                """, UUID.randomUUID(), seriesId, series.getRevision(), effectiveFrom,
                previousRule, nextRule, now());
        materializeAfterRuleValidation(series, nextPattern);
        return response(series);
    }

    private FixedAppointmentPreviewResponse buildEditPreview(FixedAppointmentSeriesEntity series,
                                                              FixedAppointmentSeriesEditRequest request) {
        if (request == null || request.effectiveFrom() == null) {
            throw new BusinessException("Informe a data a partir da qual a série muda.");
        }
        if (series.getStatus() != FixedAppointmentSeriesStatus.ACTIVE) {
            throw new BusinessException("Somente uma série ativa pode ser editada para datas futuras.");
        }
        if (request.recurrence() != series.getRecurrence()) {
            throw new BusinessException("A troca entre recorrência semanal e mensal exige encerrar esta série e criar outra; as reservas existentes serão preservadas.");
        }
        LocalDate effectiveFrom = request.effectiveFrom();
        if (effectiveFrom.isBefore(LocalDate.now(clock.withZone(BUSINESS_ZONE)))) {
            throw new BusinessException("A alteração futura não pode começar em uma data passada.");
        }
        if (exceptions.findBySeriesId(series.getId()).stream()
                .anyMatch(item -> !item.getOriginalOccurrenceDate().isBefore(effectiveFrom))) {
            throw new BusinessException("Resolva as exceções futuras individualmente antes de alterar a regra da série.");
        }
        FixedAppointmentPattern nextPattern = pattern(request.recurrence(), request.dayOfWeek(),
                request.dayOfMonth(), request.weekdayOrdinal(), request.appointmentTime(), effectiveFrom, request.endDate());
        List<ServiceEntity> nextServices = resolveServices(series.getBarbershop().getId(), request.serviceIds());
        LocalDate today = LocalDate.now(clock.withZone(BUSINESS_ZONE));
        LocalDate through = today.plusDays(weekly.getMaxBookingDays(series.getBarber().getId()));
        if (request.endDate() != null && request.endDate().isBefore(through)) through = request.endDate();
        List<LocalDateTime> proposed = through.isBefore(effectiveFrom)
                ? List.of() : calculator.occurrences(nextPattern, effectiveFrom, through);
        List<AppointmentEntity> current = appointments
                .findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDateGreaterThanEqualOrderByFixedOriginalOccurrenceDateAsc(
                        series.getId(), effectiveFrom).stream()
                .filter(item -> item.getStatus() == AppointmentStatus.SCHEDULED).toList();
        int movingCount = Math.min(current.size(), proposed.size());
        Set<UUID> appointmentsBeingMoved = current.subList(0, movingCount).stream()
                .map(AppointmentEntity::getId)
                .collect(java.util.stream.Collectors.toSet());
        weekly.lockSchedule(series.getBarber().getId());
        validateRuleAgainstCurrentSchedule(series.getBarber().getId(), nextPattern, series.getId(),
                Map.of(), appointmentsBeingMoved);

        List<FixedAppointmentPreviewResponse.AppointmentChange> changes = new ArrayList<>();
        for (int index = 0; index < current.size(); index++) {
            changes.add(new FixedAppointmentPreviewResponse.AppointmentChange(
                    current.get(index).getId(), current.get(index).getAppointmentDateTime(),
                    index < proposed.size() ? proposed.get(index) : null,
                    current.get(index).getStatus().name()));
        }
        LocalDateTime validationNow = now();
        if (changes.stream().anyMatch(change -> change.proposedDateTime() != null
                && !change.proposedDateTime().isAfter(validationNow))) {
            throw new BusinessException("O horário do agendamento deve estar no futuro.");
        }
        long revision = series.getRevision();
        String token = editPreviewToken(series, request, changes, proposed, revision);
        return new FixedAppointmentPreviewResponse(token, revision, effectiveFrom, List.copyOf(changes),
                List.copyOf(proposed), List.of());
    }

    private String editPreviewToken(FixedAppointmentSeriesEntity series, FixedAppointmentSeriesEditRequest request,
            List<FixedAppointmentPreviewResponse.AppointmentChange> changes,
            List<LocalDateTime> proposed, long revision) {
        StringBuilder canonical = new StringBuilder().append(series.getId()).append('|').append(revision).append('|')
                .append(request.effectiveFrom()).append('|').append(request.recurrence()).append('|')
                .append(request.dayOfWeek()).append('|').append(request.dayOfMonth()).append('|')
                .append(request.weekdayOrdinal()).append('|')
                .append(request.appointmentTime()).append('|').append(request.endDate()).append('|');
        request.serviceIds().stream().sorted().forEach(id -> canonical.append(id).append(','));
        changes.forEach(change -> canonical.append('|').append(change.appointmentId()).append(':')
                .append(change.currentDateTime()).append('>').append(change.proposedDateTime()).append(':').append(change.status()));
        proposed.forEach(value -> canonical.append('|').append(value));
        return sha256(canonical.toString());
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 não está disponível.", impossible);
        }
    }

    private String ruleJson(FixedAppointmentSeriesEntity series, List<UUID> serviceIds) {
        String dayOfWeek = series.getDayOfWeek() == null ? "null" : "\"" + series.getDayOfWeek().name() + "\"";
        String dayOfMonth = series.getDayOfMonth() == null ? "null" : series.getDayOfMonth().toString();
        String weekdayOrdinal = series.getWeekdayOrdinal() == null ? "null" : "\"" + series.getWeekdayOrdinal().name() + "\"";
        String servicesJson = serviceIds.stream().map(id -> "\"" + id + "\"")
                .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        return "{\"recurrence\":\"" + series.getRecurrence().name() + "\",\"dayOfWeek\":" + dayOfWeek
                + ",\"dayOfMonth\":" + dayOfMonth + ",\"weekdayOrdinal\":" + weekdayOrdinal
                + ",\"appointmentTime\":\"" + series.getAppointmentTime()
                + "\",\"startDate\":\"" + series.getStartDate() + "\",\"endDate\":"
                + (series.getEndDate() == null ? "null" : "\"" + series.getEndDate() + "\"")
                + ",\"serviceIds\":" + servicesJson + "}";
    }

    @Transactional(readOnly = true)
    public FixedAppointmentSeriesResponse response(FixedAppointmentSeriesEntity series) {
        List<UUID> serviceIds = seriesServices.findByIdSeriesId(series.getId()).stream()
                .map(item -> item.getService().getId()).toList();
        List<AppointmentEntity> materialized = appointments
                .findByFixedAppointmentSeriesIdAndAppointmentDateTimeGreaterThanEqualOrderByAppointmentDateTimeAsc(
                        series.getId(), LocalDateTime.now(clock.withZone(BUSINESS_ZONE)));
        LocalDate today = LocalDate.now(clock.withZone(BUSINESS_ZONE));
        List<FixedAppointmentReservationService.Reservation> upcoming = reservations.reservations(
                series, today, today.plusYears(2));
        LocalDateTime next = upcoming.stream().map(FixedAppointmentReservationService.Reservation::start)
                .filter(value -> !value.isBefore(LocalDateTime.now(clock.withZone(BUSINESS_ZONE))))
                .min(Comparator.naturalOrder()).orElse(null);
        return new FixedAppointmentSeriesResponse(series.getId(), series.getCustomer().getId(),
                series.getCustomer().getName(), series.getCustomer().getPhone(), series.getBarber().getId(),
                series.getBarber().getName(), series.getRecurrence(), series.getDayOfWeek(), series.getDayOfMonth(),
                series.getWeekdayOrdinal(),
                series.getAppointmentTime(), series.getStartDate(), series.getEndDate(), series.getStatus(),
                series.getRevision(), serviceIds, next,
                materialized.stream().filter(a -> a.getStatus() == AppointmentStatus.SCHEDULED).count());
    }

    @Transactional
    public void materializeActiveSeries() {
        for (FixedAppointmentSeriesEntity series : seriesRepository.findAll()) {
            if (series.getStatus() == FixedAppointmentSeriesStatus.ACTIVE) {
                materialize(series);
            }
        }
    }

    @Transactional
    public void materializeSeries(UUID seriesId) {
        FixedAppointmentSeriesEntity series = seriesRepository.findById(seriesId)
                .orElseThrow(() -> new NotFoundException("Série de cliente fixo não encontrada."));
        if (series.getStatus() != FixedAppointmentSeriesStatus.ACTIVE) return;
        weekly.lockSchedule(series.getBarber().getId());
        materialize(series);
    }

    private void materialize(FixedAppointmentSeriesEntity series) {
        materialize(series, null);
    }

    private void materializeAfterRuleValidation(FixedAppointmentSeriesEntity series,
                                                FixedAppointmentPattern validatedPattern) {
        materialize(series, new ValidatedRuleRange(validatedPattern.startDate(), validationThrough(validatedPattern)));
    }

    private void materialize(FixedAppointmentSeriesEntity series, ValidatedRuleRange validatedRule) {
        LocalDate today = LocalDate.now(clock.withZone(BUSINESS_ZONE));
        LocalDate through = today.plusDays(weekly.getMaxBookingDays(series.getBarber().getId()));
        FixedAppointmentPattern pattern = pattern(series.getRecurrence(), series.getDayOfWeek(),
                series.getDayOfMonth(), series.getWeekdayOrdinal(), series.getAppointmentTime(), series.getStartDate(), series.getEndDate());
        Map<LocalDate, FixedAppointmentOccurrenceExceptionEntity> exceptionsByDate = new HashMap<>();
        exceptions.findBySeriesId(series.getId()).forEach(item -> exceptionsByDate.put(item.getOriginalOccurrenceDate(), item));
        List<UUID> serviceIds = seriesServices.findByIdSeriesId(series.getId()).stream()
                .map(item -> item.getService().getId()).toList();
        for (LocalDateTime ruleDateTime : calculator.occurrences(pattern, today, through)) {
            LocalDate originalDate = ruleDateTime.toLocalDate();
            if (!isActiveDate(series, originalDate)) continue;
            FixedAppointmentOccurrenceExceptionEntity exception = exceptionsByDate.get(originalDate);
            if (exception != null && exception.getExceptionType() == FixedAppointmentExceptionType.SKIPPED) continue;
            LocalDateTime appointmentDateTime = exception != null
                    && exception.getExceptionType() == FixedAppointmentExceptionType.OVERRIDE
                    ? exception.getReplacementDateTime() : ruleDateTime;
            if (appointmentDateTime == null || appointmentDateTime.toLocalDate().isBefore(today)
                    || appointmentDateTime.toLocalDate().isAfter(through)
                    || !appointmentDateTime.isAfter(LocalDateTime.now(clock.withZone(BUSINESS_ZONE)))) continue;
            if (appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(series.getId(), originalDate).isPresent()) {
                continue;
            }
            createOccurrence(series, serviceIds, appointmentDateTime, originalDate, validatedRule);
        }
        // An earlier rule date can have been moved into the current booking horizon.
        for (FixedAppointmentOccurrenceExceptionEntity exception : exceptionsByDate.values()) {
            if (exception.getExceptionType() != FixedAppointmentExceptionType.OVERRIDE
                    || exception.getReplacementDateTime() == null
                    || exception.getReplacementDateTime().toLocalDate().isBefore(today)
                    || exception.getReplacementDateTime().toLocalDate().isAfter(through)
                    || appointments.findByFixedAppointmentSeriesIdAndFixedOriginalOccurrenceDate(
                            series.getId(), exception.getOriginalOccurrenceDate()).isPresent()) continue;
            createOccurrence(series, serviceIds, exception.getReplacementDateTime(),
                    exception.getOriginalOccurrenceDate(), validatedRule);
        }
    }

    private void createOccurrence(FixedAppointmentSeriesEntity series, List<UUID> serviceIds,
                                  LocalDateTime appointmentDateTime, LocalDate originalDate,
                                  ValidatedRuleRange validatedRule) {
        if (validatedRule != null && validatedRule.contains(originalDate)) {
            appointmentService.createFixedOccurrenceAfterSeriesValidation(series.getBarber().getId(),
                    series.getCustomer().getId(), serviceIds, appointmentDateTime, series.getId(), originalDate);
        } else {
            appointmentService.createFixedOccurrence(series.getBarber().getId(), series.getCustomer().getId(),
                    serviceIds, appointmentDateTime, series.getId(), originalDate);
        }
    }

    private void validateRuleAgainstCurrentSchedule(UUID barberId, FixedAppointmentPattern pattern) {
        validateRuleAgainstCurrentSchedule(barberId, pattern, null, Map.of());
    }

    private void validateRuleAgainstCurrentSchedule(UUID barberId, FixedAppointmentPattern pattern, UUID ignoredSeriesId) {
        validateRuleAgainstCurrentSchedule(barberId, pattern, ignoredSeriesId, Map.of());
    }

    private void validateRuleAgainstCurrentSchedule(UUID barberId, FixedAppointmentPattern pattern,
            UUID ignoredSeriesId, Map<LocalDate, FixedAppointmentOccurrenceResolution> resolutionMap) {
        validateRuleAgainstCurrentSchedule(barberId, pattern, ignoredSeriesId, resolutionMap, Set.of());
    }

    private void validateRuleAgainstCurrentSchedule(UUID barberId, FixedAppointmentPattern pattern,
            UUID ignoredSeriesId, Map<LocalDate, FixedAppointmentOccurrenceResolution> resolutionMap,
            Set<UUID> ignoredAppointmentIds) {
        LocalDate through = validationThrough(pattern);
        BarberScheduleEntity schedule = barberSchedules.findByBarberId(barberId)
                .orElseThrow(() -> new NotFoundException("Configuração da agenda não encontrada."));
        List<WeeklyScheduleEntity> weeklyDays = weeklySchedules
                .findByBarberScheduleIdOrderByDayOfWeek(schedule.getId());
        Map<UUID, DayOfWeek> dayByScheduleId = new HashMap<>();
        Map<DayOfWeek, WeeklyScheduleEntity> scheduleByDay = new HashMap<>();
        Map<DayOfWeek, Integer> durationsByDay = new HashMap<>();
        for (WeeklyScheduleEntity day : weeklyDays) {
            dayByScheduleId.put(day.getId(), day.getDayOfWeek());
            scheduleByDay.put(day.getDayOfWeek(), day);
            durationsByDay.put(day.getDayOfWeek(), day.getDefaultDurationMinutes());
        }
        Map<DayOfWeek, Set<LocalTime>> slotsByDay = new HashMap<>();
        for (DayOfWeek day : DayOfWeek.values()) slotsByDay.put(day, new HashSet<>());
        weeklyScheduleSlots.findByWeeklyScheduleIdIn(dayByScheduleId.keySet()).forEach(slot -> {
            DayOfWeek day = dayByScheduleId.get(slot.getWeeklySchedule().getId());
            if (day != null) slotsByDay.get(day).add(slot.getSlotTime());
        });
        Map<DayOfWeek, FixedAppointmentScheduleConflictDetector.ScheduleDay> scheduleSnapshot = new HashMap<>();
        for (DayOfWeek day : DayOfWeek.values()) {
            WeeklyScheduleEntity entity = scheduleByDay.get(day);
            if (entity == null) throw new NotFoundException("Agenda semanal não encontrada para o dia: " + day);
            scheduleSnapshot.put(day, new FixedAppointmentScheduleConflictDetector.ScheduleDay(
                    entity.isWorkingDay(), slotsByDay.get(day), entity.getDefaultDurationMinutes(),
                    entity.getBreakStartTime(), entity.getBreakEndTime()));
        }

        if (resolutionMap.keySet().stream().anyMatch(date -> date.isAfter(through)
                || !calculator.occursOn(pattern, date))) {
            throw new BusinessException("A resolução informada não corresponde a uma ocorrência desta regra.");
        }

        LocalDate firstCheckedDate = pattern.startDate();
        LocalDate lastCheckedDate = through;
        for (FixedAppointmentOccurrenceResolution resolution : resolutionMap.values()) {
            if (resolution.type() == FixedAppointmentExceptionType.OVERRIDE) {
                firstCheckedDate = firstCheckedDate.isBefore(resolution.replacementDateTime().toLocalDate())
                        ? firstCheckedDate : resolution.replacementDateTime().toLocalDate();
                lastCheckedDate = lastCheckedDate.isAfter(resolution.replacementDateTime().toLocalDate())
                        ? lastCheckedDate : resolution.replacementDateTime().toLocalDate();
            }
        }
        LocalDateTime queryStart = firstCheckedDate.minusDays(1).atStartOfDay();
        LocalDateTime queryEnd = lastCheckedDate.plusDays(2).atStartOfDay();
        List<ScheduleBlockEntity> blocks = scheduleBlocks
                .findByBarberScheduleAndStartDateTimeLessThanAndEndDateTimeGreaterThan(
                        schedule, queryEnd, queryStart);
        List<AppointmentEntity> scheduledAppointments = appointments
                .findScheduledForFixedSeriesValidation(barberId, queryStart, queryEnd).stream()
                .filter(item -> !ignoredAppointmentIds.contains(item.getId()))
                .toList();
        List<ScheduleExtraSlotEntity> existingExtraSlots = scheduleExtraSlots
                .findByBarberScheduleIdAndSlotDateTimeBetweenOrderBySlotDateTime(
                        schedule.getId(), queryStart, queryEnd);
        Map<UUID, Set<LocalDate>> materializedOccurrenceDates = new HashMap<>();
        appointments.findMaterializedOccurrenceDatesForFixedSeriesValidation(barberId,
                queryStart, queryEnd).forEach(item -> materializedOccurrenceDates
                .computeIfAbsent(item.getSeriesId(), ignored -> new HashSet<>()).add(item.getOriginalOccurrenceDate()));

        FixedAppointmentPatternConflictDetector.PatternWindow proposedWindow =
                new FixedAppointmentPatternConflictDetector.PatternWindow(pattern, pattern.startDate(), through,
                        durationsByDay, resolutionMap.keySet());
        Map<LocalDate, String> conflictsByRuleDate = new java.util.TreeMap<>();

        FixedAppointmentScheduleConflictDetector.ScheduleConflict scheduleConflict = scheduleConflictDetector
                .firstConflict(pattern, through, resolutionMap.keySet(), scheduleSnapshot);
        if (scheduleConflict != null) {
            putConflict(conflictsByRuleDate, scheduleConflict.date(), scheduleConflictMessage(scheduleConflict));
        }
        for (FixedAppointmentOccurrenceResolution resolution : resolutionMap.values()) {
            if (resolution.type() != FixedAppointmentExceptionType.OVERRIDE) continue;
            FixedAppointmentScheduleConflictDetector.ScheduleConflict overrideConflict =
                    scheduleConflictDetector.conflictAt(resolution.replacementDateTime(), scheduleSnapshot);
            if (overrideConflict != null) {
                putConflict(conflictsByRuleDate, resolution.originalDate(),
                        scheduleConflictMessage(new FixedAppointmentScheduleConflictDetector.ScheduleConflict(
                                resolution.replacementDateTime().toLocalDate(), overrideConflict.kind())));
            }
        }

        LocalDate firstBlockConflict = null;
        for (ScheduleBlockEntity block : blocks) {
            LocalDate conflict = patternConflictDetector.firstConflictWithInterval(proposedWindow,
                    block.getStartDateTime(), block.getEndDateTime()).orElse(null);
            firstBlockConflict = earlierConflict(firstBlockConflict, conflict);
        }
        if (firstBlockConflict != null) {
            putConflict(conflictsByRuleDate, firstBlockConflict,
                    "A regra fixa conflita com um bloqueio da agenda em " + firstBlockConflict + ".");
        }
        for (FixedAppointmentOccurrenceResolution resolution : resolutionMap.values()) {
            if (resolution.type() != FixedAppointmentExceptionType.OVERRIDE) continue;
            LocalDateTime start = resolution.replacementDateTime();
            LocalDateTime end = start.plusMinutes(durationsByDay.get(start.getDayOfWeek()));
            if (blocks.stream().anyMatch(block -> overlaps(start, end,
                    block.getStartDateTime(), block.getEndDateTime()))) {
                putConflict(conflictsByRuleDate, resolution.originalDate(),
                        "A regra fixa conflita com um bloqueio da agenda em " + start.toLocalDate() + ".");
            }
        }

        LocalDate firstAppointmentConflict = null;
        for (AppointmentEntity appointment : scheduledAppointments) {
            LocalDate conflict = patternConflictDetector.firstConflictWithOneOff(proposedWindow,
                    appointment.getAppointmentDateTime(), appointment.getReservedDurationMinutes()).orElse(null);
            firstAppointmentConflict = earlierConflict(firstAppointmentConflict, conflict);
        }
        if (firstAppointmentConflict != null) {
            putConflict(conflictsByRuleDate, firstAppointmentConflict,
                    "A regra fixa conflita com um agendamento confirmado em " + firstAppointmentConflict + ".");
        }
        LocalDate firstExtraConflict = null;
        for (ScheduleExtraSlotEntity extra : existingExtraSlots) {
            LocalDate conflict = patternConflictDetector.firstConflictWithOneOff(proposedWindow,
                    extra.getSlotDateTime(), extra.getDurationMinutes()).orElse(null);
            firstExtraConflict = earlierConflict(firstExtraConflict, conflict);
        }
        if (firstExtraConflict != null) {
            putConflict(conflictsByRuleDate, firstExtraConflict,
                    "A regra fixa conflita com um horário extra em " + firstExtraConflict + ".");
        }
        for (FixedAppointmentOccurrenceResolution resolution : resolutionMap.values()) {
            if (resolution.type() != FixedAppointmentExceptionType.OVERRIDE) continue;
            LocalDateTime start = resolution.replacementDateTime();
            LocalDateTime end = start.plusMinutes(durationsByDay.get(start.getDayOfWeek()));
            if (scheduledAppointments.stream().anyMatch(item -> overlaps(start, end,
                    item.getAppointmentDateTime(), item.getAppointmentDateTime()
                            .plusMinutes(item.getReservedDurationMinutes())))) {
                putConflict(conflictsByRuleDate, resolution.originalDate(),
                        "A regra fixa conflita com um agendamento confirmado em " + start.toLocalDate() + ".");
            }
            if (existingExtraSlots.stream().anyMatch(extra -> overlaps(start, end,
                    extra.getSlotDateTime(), extra.getSlotDateTime().plusMinutes(extra.getDurationMinutes())))) {
                putConflict(conflictsByRuleDate, resolution.originalDate(),
                        "A regra fixa conflita com um horário extra em " + start.toLocalDate() + ".");
            }
        }

        LocalDate firstSeriesConflict = firstRecurringSeriesConflict(barberId, pattern, through,
                resolutionMap, ignoredSeriesId, durationsByDay, materializedOccurrenceDates);
        if (firstSeriesConflict != null) {
            LocalDate ruleDate = ruleDateForActualDate(pattern, through, resolutionMap, firstSeriesConflict);
            if (ruleDate != null) putConflict(conflictsByRuleDate, ruleDate,
                    "A regra fixa conflita com outra série em " + firstSeriesConflict + ".");
        }

        for (FixedAppointmentOccurrenceResolution resolution : resolutionMap.values()) {
            if (resolution.type() != FixedAppointmentExceptionType.OVERRIDE) continue;
            LocalDateTime start = resolution.replacementDateTime();
            LocalDateTime end = start.plusMinutes(durationsByDay.get(start.getDayOfWeek()));
            if (reservations.hasConflict(barberId, start, end, ignoredSeriesId)) {
                putConflict(conflictsByRuleDate, resolution.originalDate(),
                        "A regra fixa conflita com outra série em " + start.toLocalDate() + ".");
            }
        }

        firstSameSeriesConflict(pattern, through, resolutionMap, durationsByDay).ifPresent(conflict ->
                putConflict(conflictsByRuleDate, conflict.originalDate(),
                        "Duas ocorrências da série se sobrepõem em " + conflict.actualDateTime().toLocalDate() + "."));

        if (!conflictsByRuleDate.isEmpty()) throw new BusinessException(conflictsByRuleDate.values().iterator().next());
    }

    private LocalDate validationThrough(FixedAppointmentPattern pattern) {
        LocalDate fourHundredYears = pattern.startDate().plusYears(400);
        return pattern.endDate() != null && pattern.endDate().isBefore(fourHundredYears)
                ? pattern.endDate() : fourHundredYears;
    }

    private String scheduleConflictMessage(FixedAppointmentScheduleConflictDetector.ScheduleConflict conflict) {
        if (conflict.kind() == FixedAppointmentScheduleConflictDetector.ConflictKind.BREAK) {
            return "A regra fixa conflita com o intervalo de almoço em " + conflict.date() + ".";
        }
        return "A regra fixa inclui uma data sem expediente ou fora da grade: " + conflict.date() + ".";
    }

    private LocalDate ruleDateForActualDate(FixedAppointmentPattern pattern, LocalDate through,
            Map<LocalDate, FixedAppointmentOccurrenceResolution> resolutionMap, LocalDate actualDate) {
        LocalDate overrideRuleDate = resolutionMap.values().stream()
                .filter(item -> item.type() == FixedAppointmentExceptionType.OVERRIDE
                        && item.replacementDateTime().toLocalDate().equals(actualDate))
                .map(FixedAppointmentOccurrenceResolution::originalDate)
                .min(LocalDate::compareTo).orElse(null);
        if (overrideRuleDate != null) return overrideRuleDate;
        return !actualDate.isAfter(through) && !resolutionMap.containsKey(actualDate)
                && calculator.occursOn(pattern, actualDate) ? actualDate : null;
    }

    private java.util.Optional<SameSeriesConflict> firstSameSeriesConflict(FixedAppointmentPattern pattern,
            LocalDate through, Map<LocalDate, FixedAppointmentOccurrenceResolution> resolutionMap,
            Map<DayOfWeek, Integer> durationsByDay) {
        List<ProposedOccurrence> candidates = new ArrayList<>();
        for (FixedAppointmentOccurrenceResolution resolution : resolutionMap.values()) {
            if (resolution.type() != FixedAppointmentExceptionType.OVERRIDE) continue;
            candidates.add(new ProposedOccurrence(resolution.originalDate(), resolution.replacementDateTime(),
                    durationsByDay.get(resolution.replacementDateTime().getDayOfWeek())));
            LocalDate targetDate = resolution.replacementDateTime().toLocalDate();
            if (!targetDate.isAfter(through) && !resolutionMap.containsKey(targetDate)
                    && calculator.occursOn(pattern, targetDate)) {
                candidates.add(new ProposedOccurrence(targetDate, targetDate.atTime(pattern.localTime()),
                        durationsByDay.get(targetDate.getDayOfWeek())));
            }
        }
        candidates.sort(Comparator.comparing(ProposedOccurrence::ruleDate)
                .thenComparing(ProposedOccurrence::actualDateTime));
        Map<LocalDate, List<ProposedOccurrence>> byActualDate = new HashMap<>();
        for (ProposedOccurrence candidate : candidates) {
            List<ProposedOccurrence> sameDate = byActualDate.computeIfAbsent(
                    candidate.actualDateTime().toLocalDate(), ignored -> new ArrayList<>());
            boolean overlaps = sameDate.stream().anyMatch(existing -> overlaps(candidate.actualDateTime(),
                    candidate.actualDateTime().plusMinutes(candidate.durationMinutes()), existing.actualDateTime(),
                    existing.actualDateTime().plusMinutes(existing.durationMinutes())));
            if (overlaps) return java.util.Optional.of(new SameSeriesConflict(candidate.ruleDate(), candidate.actualDateTime()));
            sameDate.add(candidate);
        }
        return java.util.Optional.empty();
    }

    private void putConflict(Map<LocalDate, String> conflicts, LocalDate ruleDate, String message) {
        conflicts.putIfAbsent(ruleDate, message);
    }

    private LocalDate firstRecurringSeriesConflict(UUID barberId, FixedAppointmentPattern proposedPattern,
            LocalDate proposedThrough, Map<LocalDate, FixedAppointmentOccurrenceResolution> proposedResolutions,
            UUID ignoredSeriesId, Map<DayOfWeek, Integer> durationsByDay,
            Map<UUID, Set<LocalDate>> materializedOccurrenceDates) {
        Set<LocalDate> proposedExcludedDates = proposedResolutions.keySet();
        FixedAppointmentPatternConflictDetector.PatternWindow proposed =
                new FixedAppointmentPatternConflictDetector.PatternWindow(proposedPattern,
                        proposedPattern.startDate(), proposedThrough, durationsByDay, proposedExcludedDates);
        LocalDate firstConflict = null;

        LocalDate rangeFrom = proposedPattern.startDate().minusDays(1);
        LocalDate rangeThrough = proposedThrough.plusDays(1);
        List<FixedAppointmentSeriesEntity> relevantSeries = seriesRepository.findPotentialConflictCandidates(
                        barberId, FixedAppointmentSeriesStatus.ACTIVE, rangeFrom, rangeThrough,
                        rangeFrom.atStartOfDay(), rangeThrough.plusDays(1).atStartOfDay(),
                        FixedAppointmentExceptionType.OVERRIDE).stream()
                .filter(item -> !item.getId().equals(ignoredSeriesId))
                .toList();

        List<UUID> relevantSeriesIds = relevantSeries.stream()
                .map(FixedAppointmentSeriesEntity::getId)
                .toList();
        Map<UUID, List<FixedAppointmentOccurrenceExceptionEntity>> exceptionsBySeries = relevantSeriesIds.isEmpty()
                ? Map.of()
                : exceptions.findBySeriesIdInOrderBySeriesIdAscOriginalOccurrenceDateAsc(relevantSeriesIds).stream()
                    .collect(Collectors.groupingBy(item -> item.getSeries().getId()));
        Map<UUID, List<FixedAppointmentActiveWindowEntity>> windowsBySeries = relevantSeriesIds.isEmpty()
                ? Map.of()
                : activeWindows.findBySeriesIdInOrderBySeriesIdAscStartsOnAsc(relevantSeriesIds).stream()
                    .collect(Collectors.groupingBy(item -> item.getSeries().getId()));

        for (FixedAppointmentSeriesEntity existingSeries : relevantSeries) {
            FixedAppointmentPattern existingPattern = pattern(existingSeries.getRecurrence(),
                    existingSeries.getDayOfWeek(), existingSeries.getDayOfMonth(), existingSeries.getWeekdayOrdinal(),
                    existingSeries.getAppointmentTime(), existingSeries.getStartDate(), existingSeries.getEndDate());
            List<FixedAppointmentOccurrenceExceptionEntity> seriesExceptions = exceptionsBySeries
                    .getOrDefault(existingSeries.getId(), List.of());
            Set<LocalDate> excludedDates = new HashSet<>(materializedOccurrenceDates
                    .getOrDefault(existingSeries.getId(), Set.of()));
            seriesExceptions.stream().map(FixedAppointmentOccurrenceExceptionEntity::getOriginalOccurrenceDate)
                    .forEach(excludedDates::add);
            List<FixedAppointmentActiveWindowEntity> windows = windowsBySeries
                    .getOrDefault(existingSeries.getId(), List.of());

            if (windows.isEmpty()) {
                LocalDate from = existingSeries.getStartDate();
                LocalDate through = existingSeries.getEndDate() == null ? proposedThrough
                        : existingSeries.getEndDate();
                firstConflict = earlierConflict(firstConflict, comparePatterns(proposed, existingPattern,
                        from, through, durationsByDay, excludedDates));
                firstConflict = earlierConflict(firstConflict, compareOverrides(proposed, existingPattern,
                        seriesExceptions, windows, true, existingSeries, durationsByDay,
                        materializedOccurrenceDates.getOrDefault(existingSeries.getId(), Set.of())));
            } else {
                for (FixedAppointmentActiveWindowEntity window : windows) {
                    LocalDate from = window.getStartsOn();
                    LocalDate through = window.getEndsOn() == null ? proposedThrough : window.getEndsOn();
                    firstConflict = earlierConflict(firstConflict, comparePatterns(proposed, existingPattern,
                            from, through, durationsByDay, excludedDates));
                    firstConflict = earlierConflict(firstConflict, compareOverrides(proposed, existingPattern,
                            seriesExceptions, List.of(window), false, existingSeries, durationsByDay,
                            materializedOccurrenceDates.getOrDefault(existingSeries.getId(), Set.of())));
                }
            }
        }
        return firstConflict;
    }

    private LocalDate comparePatterns(FixedAppointmentPatternConflictDetector.PatternWindow proposed,
            FixedAppointmentPattern existingPattern, LocalDate existingFrom, LocalDate existingThrough,
            Map<DayOfWeek, Integer> durationsByDay, Set<LocalDate> excludedDates) {
        if (existingThrough.isBefore(existingFrom)) return null;
        var existing = new FixedAppointmentPatternConflictDetector.PatternWindow(existingPattern,
                existingFrom, existingThrough, durationsByDay, excludedDates);
        return patternConflictDetector.firstConflict(proposed, existing)
                .map(FixedAppointmentPatternConflictDetector.Conflict::proposedDate).orElse(null);
    }

    private LocalDate compareOverrides(FixedAppointmentPatternConflictDetector.PatternWindow proposed,
            FixedAppointmentPattern existingPattern,
            List<FixedAppointmentOccurrenceExceptionEntity> seriesExceptions,
            List<FixedAppointmentActiveWindowEntity> windows, boolean defaultWindow,
            FixedAppointmentSeriesEntity existingSeries, Map<DayOfWeek, Integer> durationsByDay,
            Set<LocalDate> materializedDates) {
        LocalDate firstConflict = null;
        for (FixedAppointmentOccurrenceExceptionEntity exception : seriesExceptions) {
            if (exception.getExceptionType() != FixedAppointmentExceptionType.OVERRIDE
                    || exception.getReplacementDateTime() == null
                    || materializedDates.contains(exception.getOriginalOccurrenceDate())
                    || calculator.occurrences(existingPattern, exception.getOriginalOccurrenceDate(),
                            exception.getOriginalOccurrenceDate()).isEmpty()) continue;
            boolean active = defaultWindow
                    ? existingSeries.getStatus() == FixedAppointmentSeriesStatus.ACTIVE
                        && !exception.getOriginalOccurrenceDate().isBefore(existingSeries.getStartDate())
                        && (existingSeries.getEndDate() == null
                            || !exception.getOriginalOccurrenceDate().isAfter(existingSeries.getEndDate()))
                    : windows.stream().anyMatch(window -> !exception.getOriginalOccurrenceDate().isBefore(window.getStartsOn())
                        && (window.getEndsOn() == null
                            || !exception.getOriginalOccurrenceDate().isAfter(window.getEndsOn())));
            if (!active) continue;
            LocalDateTime replacement = exception.getReplacementDateTime();
            int duration = durationsByDay.getOrDefault(replacement.getDayOfWeek(), 30);
            LocalDate conflict = patternConflictDetector.firstConflictWithOneOff(proposed, replacement, duration)
                    .orElse(null);
            firstConflict = earlierConflict(firstConflict, conflict);
        }
        return firstConflict;
    }

    private LocalDate earlierConflict(LocalDate current, LocalDate candidate) {
        return candidate != null && (current == null || candidate.isBefore(current)) ? candidate : current;
    }

    private Map<LocalDate, FixedAppointmentOccurrenceResolution> resolutions(FixedAppointmentPattern pattern,
            List<FixedAppointmentOccurrenceResolution> requested) {
        if (requested == null || requested.isEmpty()) return Map.of();
        Map<LocalDate, FixedAppointmentOccurrenceResolution> result = new HashMap<>();
        for (FixedAppointmentOccurrenceResolution resolution : requested) {
            if (resolution == null || resolution.originalDate() == null || resolution.type() == null) {
                throw new BusinessException("Cada resolução precisa identificar a ocorrência.");
            }
            if (resolution.type() == FixedAppointmentExceptionType.SKIPPED && resolution.replacementDateTime() != null) {
                throw new BusinessException("Uma ocorrência pulada não pode ter horário substituto.");
            }
            if (resolution.type() == FixedAppointmentExceptionType.OVERRIDE
                    && (resolution.replacementDateTime() == null || !resolution.replacementDateTime().isAfter(now()))) {
                throw new BusinessException("Informe um horário substituto futuro para a ocorrência.");
            }
            if (result.put(resolution.originalDate(), resolution) != null) {
                throw new BusinessException("Há mais de uma resolução para a mesma ocorrência.");
            }
        }
        return Map.copyOf(result);
    }

    private boolean overlaps(LocalDateTime aStart, LocalDateTime aEnd, LocalDateTime bStart, LocalDateTime bEnd) {
        return aStart.isBefore(bEnd) && aEnd.isAfter(bStart);
    }

    private FixedAppointmentPattern pattern(FixedAppointmentRecurrence recurrence, DayOfWeek dayOfWeek,
            Integer dayOfMonth, FixedAppointmentWeekdayOrdinal weekdayOrdinal,
            LocalTime time, LocalDate start, LocalDate end) {
        try {
            if (recurrence == null || time == null || start == null) throw new IllegalArgumentException("Informe a regra e a data inicial.");
            return switch (recurrence) {
                case WEEKLY -> {
                    if (dayOfMonth != null || weekdayOrdinal != null) {
                        throw new IllegalArgumentException("A regra semanal não aceita campos mensais.");
                    }
                    yield FixedAppointmentPattern.weekly(dayOfWeek, time, start, end);
                }
                case MONTHLY -> {
                    if (dayOfWeek != null || weekdayOrdinal != null) {
                        throw new IllegalArgumentException("A regra mensal exige somente o dia do mês.");
                    }
                    yield FixedAppointmentPattern.monthly(dayOfMonth == null ? 0 : dayOfMonth, time, start, end);
                }
                case MONTHLY_WEEKDAY -> {
                    if (dayOfMonth != null) {
                        throw new IllegalArgumentException("A regra mensal por dia da semana não aceita dia do mês.");
                    }
                    yield FixedAppointmentPattern.monthlyWeekday(weekdayOrdinal, dayOfWeek, time, start, end);
                }
            };
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(exception.getMessage());
        }
    }

    private void applyPattern(FixedAppointmentSeriesEntity entity, FixedAppointmentPattern pattern) {
        entity.setRecurrence(pattern.recurrence());
        entity.setDayOfWeek(pattern.dayOfWeek());
        entity.setDayOfMonth(pattern.dayOfMonth());
        entity.setWeekdayOrdinal(pattern.weekdayOrdinal());
        entity.setAppointmentTime(pattern.localTime());
        entity.setStartDate(pattern.startDate());
        entity.setEndDate(pattern.endDate());
    }

    private CustomerEntity resolveCustomer(BarberEntity barber, String name, String phone) {
        if (name == null || name.isBlank() || name.trim().length() > 100) {
            throw new BusinessException("Informe o nome do cliente (até 100 caracteres).");
        }
        String normalizedPhone = normalizePhone(phone);
        List<CustomerEntity> matches = customers.findDistinctByBarberId(barber.getBarbershop().getId()).stream()
                .filter(customer -> normalizePhone(customer.getPhone()).equals(normalizedPhone)).toList();
        if (matches.size() > 1) {
            throw new BusinessException("Há mais de um cliente com este telefone. Corrija o cadastro antes de continuar.");
        }
        if (matches.size() == 1) {
            CustomerEntity customer = matches.get(0);
            customer.setName(name.trim());
            customer.setPhone(normalizedPhone);
            return customers.save(customer);
        }
        CustomerEntity customer = new CustomerEntity(name.trim(), normalizedPhone, null, null, null, true);
        customer.setBarbershop(barber.getBarbershop());
        return customers.saveAndFlush(customer);
    }

    private String normalizePhone(String phone) {
        if (phone == null) throw new BusinessException("Informe um telefone válido.");
        String digits = phone.replaceAll("\\D", "");
        if (digits.startsWith("55") && (digits.length() == 12 || digits.length() == 13)) digits = digits.substring(2);
        if (digits.length() != 10 && digits.length() != 11) throw new BusinessException("Informe um telefone brasileiro válido.");
        return digits;
    }

    private List<ServiceEntity> resolveServices(UUID barbershopId, List<UUID> serviceIds) {
        if (serviceIds.size() != new HashSet<>(serviceIds).size()) throw new BusinessException("Serviços não podem se repetir.");
        Map<UUID, ServiceEntity> available = new HashMap<>();
        services.findByBarbershopIdAndActiveTrue(barbershopId).forEach(service -> available.put(service.getId(), service));
        List<ServiceEntity> result = serviceIds.stream().map(available::get).toList();
        if (result.stream().anyMatch(java.util.Objects::isNull)) throw new NotFoundException("Serviço não encontrado nesta barbearia.");
        return result;
    }

    private FixedAppointmentSeriesEntity findSeries(UUID barbershopId, UUID seriesId) {
        return seriesRepository.findByIdAndBarbershopId(seriesId, barbershopId)
                .orElseThrow(() -> new NotFoundException("Série de cliente fixo não encontrada."));
    }

    private FixedAppointmentSeriesEntity lockSeries(UUID barbershopId, UUID seriesId) {
        FixedAppointmentSeriesEntity candidate = findSeries(barbershopId, seriesId);
        weekly.lockSchedule(candidate.getBarber().getId());
        return seriesRepository.findByIdAndBarbershopIdForUpdate(seriesId, barbershopId)
                .orElseThrow(() -> new NotFoundException("Série de cliente fixo não encontrada."));
    }

    private LocalDate requireEffectiveDate(FixedAppointmentActionRequest request) {
        if (request == null || request.effectiveFrom() == null) throw new BusinessException("Informe a data de início.");
        return request.effectiveFrom();
    }

    private void closeWindowsFrom(FixedAppointmentSeriesEntity series, LocalDate effectiveFrom) {
        for (FixedAppointmentActiveWindowEntity window : activeWindows.findBySeriesIdOrderByStartsOn(series.getId())) {
            if (!window.getStartsOn().isBefore(effectiveFrom)) {
                activeWindows.delete(window);
            } else if (window.getEndsOn() == null || !window.getEndsOn().isBefore(effectiveFrom)) {
                window.setEndsOn(effectiveFrom.minusDays(1));
                activeWindows.save(window);
            }
        }
    }

    private void replaceWindowsFrom(FixedAppointmentSeriesEntity series, LocalDate effectiveFrom,
                                   LocalDate endDate) {
        List<FixedAppointmentActiveWindowEntity> windows = activeWindows
                .findBySeriesIdOrderByStartsOn(series.getId());
        FixedAppointmentActiveWindowEntity exact = windows.stream()
                .filter(window -> window.getStartsOn().equals(effectiveFrom)).findFirst().orElse(null);
        for (FixedAppointmentActiveWindowEntity window : windows) {
            if (window.getStartsOn().isAfter(effectiveFrom)) {
                activeWindows.delete(window);
            } else if (window.getStartsOn().isBefore(effectiveFrom)
                    && (window.getEndsOn() == null || !window.getEndsOn().isBefore(effectiveFrom))) {
                window.setEndsOn(effectiveFrom.minusDays(1));
                activeWindows.save(window);
            }
        }
        if (exact == null) {
            exact = new FixedAppointmentActiveWindowEntity();
            exact.setSeries(series);
            exact.setStartsOn(effectiveFrom);
            exact.setCreatedAt(now());
        }
        exact.setEndsOn(endDate);
        activeWindows.save(exact);
    }

    private FixedAppointmentOccurrenceExceptionEntity exception(FixedAppointmentSeriesEntity series, LocalDate date) {
        return exceptions.findBySeriesIdAndOriginalOccurrenceDate(series.getId(), date)
                .orElseGet(() -> {
                    FixedAppointmentOccurrenceExceptionEntity created = new FixedAppointmentOccurrenceExceptionEntity();
                    created.setSeries(series);
                    created.setOriginalOccurrenceDate(date);
                    created.setCreatedAt(now());
                    return created;
                });
    }

    private boolean isRuleOccurrence(FixedAppointmentSeriesEntity series, LocalDate date) {
        if (date == null || date.isBefore(series.getStartDate())
                || (series.getEndDate() != null && date.isAfter(series.getEndDate()))) return false;
        FixedAppointmentPattern pattern = pattern(series.getRecurrence(), series.getDayOfWeek(), series.getDayOfMonth(),
                series.getWeekdayOrdinal(), series.getAppointmentTime(), series.getStartDate(), series.getEndDate());
        return !calculator.occurrences(pattern, date, date).isEmpty();
    }

    private boolean isActiveDate(FixedAppointmentSeriesEntity series, LocalDate date) {
        List<FixedAppointmentActiveWindowEntity> windows = activeWindows.findBySeriesIdOrderByStartsOn(series.getId());
        return windows.stream().anyMatch(window -> !date.isBefore(window.getStartsOn())
                && (window.getEndsOn() == null || !date.isAfter(window.getEndsOn())));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(BUSINESS_ZONE));
    }

    private void touch(FixedAppointmentSeriesEntity series) {
        series.setRevision(series.getRevision() + 1);
        series.setUpdatedAt(now());
    }

    private record ProposedOccurrence(LocalDate ruleDate, LocalDateTime actualDateTime, int durationMinutes) { }
    private record SameSeriesConflict(LocalDate originalDate, LocalDateTime actualDateTime) { }
}
