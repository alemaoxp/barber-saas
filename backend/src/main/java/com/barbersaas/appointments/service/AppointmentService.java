package com.barbersaas.appointments.service;

import com.barbersaas.appointments.dto.AppointmentResponse;
import com.barbersaas.appointments.dto.CreateAppointmentRequest;
import com.barbersaas.appointments.dto.DailyAgendaBlockSummary;
import com.barbersaas.appointments.dto.DailyAgendaCustomerSummary;
import com.barbersaas.appointments.dto.DailyAgendaResponse;
import com.barbersaas.appointments.dto.DailyAgendaServiceSummary;
import com.barbersaas.appointments.dto.DailyAgendaSlotResponse;
import com.barbersaas.appointments.dto.DashboardSummaryResponse;
import com.barbersaas.appointments.dto.PublicAppointmentResponse;
import com.barbersaas.appointments.dto.UpdateAppointmentRequest;
import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.event.AvailableSlotCreatedEvent;
import com.barbersaas.appointments.mapper.AppointmentMapper;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.availabilityinterest.entity.AvailabilityInterestEntity;
import com.barbersaas.availabilityinterest.enums.AvailabilityInterestStatus;
import com.barbersaas.availabilityinterest.repository.AvailabilityInterestRepository;
import com.barbersaas.availableslot.service.AvailableSlotService;
import com.barbersaas.barbers.entity.BarberEntity;
import com.barbersaas.barbers.repository.BarberRepository;
import com.barbersaas.customers.entity.CustomerEntity;
import com.barbersaas.customers.repository.CustomerRepository;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.exception.NotFoundException;
import com.barbersaas.fixedappointments.service.FixedAppointmentReservationService;
import com.barbersaas.fixedappointments.entity.FixedAppointmentOccurrenceExceptionEntity;
import com.barbersaas.fixedappointments.model.FixedAppointmentExceptionType;
import com.barbersaas.fixedappointments.repository.FixedAppointmentOccurrenceExceptionRepository;
import com.barbersaas.fixedappointments.repository.FixedAppointmentSeriesRepository;
import com.barbersaas.scheduleblock.entity.ScheduleBlockEntity;
import com.barbersaas.scheduleblock.service.ScheduleBlockService;
import com.barbersaas.scheduleextras.entity.ScheduleExtraSlotEntity;
import com.barbersaas.services.entity.ServiceEntity;
import com.barbersaas.services.repository.ServiceRepository;
import com.barbersaas.weeklyschedule.entity.WeeklyScheduleEntity;
import com.barbersaas.weeklyschedule.service.WeeklyScheduleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AppointmentService {

    private final AppointmentRepository appointmentRepository;
    private final CustomerRepository customerRepository;
    private final BarberRepository barberRepository;
    private final ServiceRepository serviceRepository;
    private final AppointmentMapper appointmentMapper;
    private final ScheduleBlockService scheduleBlockService;
    private final WeeklyScheduleService weeklyScheduleService;
    private final AvailableSlotService availableSlotService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;
    private final FixedAppointmentReservationService fixedAppointmentReservationService;
    private final FixedAppointmentSeriesRepository fixedSeriesRepository;
    private final FixedAppointmentOccurrenceExceptionRepository fixedExceptions;
    private final AvailabilityInterestRepository availabilityInterestRepository;

    public AppointmentService(
            AppointmentRepository appointmentRepository,
            CustomerRepository customerRepository,
            BarberRepository barberRepository,
            ServiceRepository serviceRepository,
            AppointmentMapper appointmentMapper,
            ScheduleBlockService scheduleBlockService,
            WeeklyScheduleService weeklyScheduleService,
            AvailableSlotService availableSlotService,
            ApplicationEventPublisher eventPublisher) {

        this(
                appointmentRepository,
                customerRepository,
                barberRepository,
                serviceRepository,
                appointmentMapper,
                scheduleBlockService,
                weeklyScheduleService,
                availableSlotService,
                eventPublisher,
                Clock.systemDefaultZone(),
                null,
                null,
                null
        );
    }

    public AppointmentService(
            AppointmentRepository appointmentRepository,
            CustomerRepository customerRepository,
            BarberRepository barberRepository,
            ServiceRepository serviceRepository,
            AppointmentMapper appointmentMapper,
            ScheduleBlockService scheduleBlockService,
            WeeklyScheduleService weeklyScheduleService,
            AvailableSlotService availableSlotService,
            ApplicationEventPublisher eventPublisher,
            Clock clock) {

        this(appointmentRepository, customerRepository, barberRepository, serviceRepository,
                appointmentMapper, scheduleBlockService, weeklyScheduleService, availableSlotService,
                eventPublisher, clock, null, null, null);
    }

    public AppointmentService(
            AppointmentRepository appointmentRepository,
            CustomerRepository customerRepository,
            BarberRepository barberRepository,
            ServiceRepository serviceRepository,
            AppointmentMapper appointmentMapper,
            ScheduleBlockService scheduleBlockService,
            WeeklyScheduleService weeklyScheduleService,
            AvailableSlotService availableSlotService,
            ApplicationEventPublisher eventPublisher,
            Clock clock,
            FixedAppointmentReservationService fixedAppointmentReservationService) {
        this(appointmentRepository, customerRepository, barberRepository, serviceRepository, appointmentMapper,
                scheduleBlockService, weeklyScheduleService, availableSlotService, eventPublisher, clock,
                fixedAppointmentReservationService, null, null);
    }

    public AppointmentService(
            AppointmentRepository appointmentRepository,
            CustomerRepository customerRepository,
            BarberRepository barberRepository,
            ServiceRepository serviceRepository,
            AppointmentMapper appointmentMapper,
            ScheduleBlockService scheduleBlockService,
            WeeklyScheduleService weeklyScheduleService,
            AvailableSlotService availableSlotService,
            ApplicationEventPublisher eventPublisher,
            Clock clock,
            FixedAppointmentReservationService fixedAppointmentReservationService,
            FixedAppointmentSeriesRepository fixedSeriesRepository,
            FixedAppointmentOccurrenceExceptionRepository fixedExceptions) {

        this(appointmentRepository, customerRepository, barberRepository, serviceRepository,
                appointmentMapper, scheduleBlockService, weeklyScheduleService, availableSlotService,
                eventPublisher, clock, fixedAppointmentReservationService, fixedSeriesRepository,
                fixedExceptions, null);
    }

    @Autowired
    public AppointmentService(
            AppointmentRepository appointmentRepository,
            CustomerRepository customerRepository,
            BarberRepository barberRepository,
            ServiceRepository serviceRepository,
            AppointmentMapper appointmentMapper,
            ScheduleBlockService scheduleBlockService,
            WeeklyScheduleService weeklyScheduleService,
            AvailableSlotService availableSlotService,
            ApplicationEventPublisher eventPublisher,
            Clock clock,
            FixedAppointmentReservationService fixedAppointmentReservationService,
            FixedAppointmentSeriesRepository fixedSeriesRepository,
            FixedAppointmentOccurrenceExceptionRepository fixedExceptions,
            AvailabilityInterestRepository availabilityInterestRepository) {

        this.appointmentRepository = appointmentRepository;
        this.customerRepository = customerRepository;
        this.barberRepository = barberRepository;
        this.serviceRepository = serviceRepository;
        this.appointmentMapper = appointmentMapper;
        this.scheduleBlockService = scheduleBlockService;
        this.weeklyScheduleService = weeklyScheduleService;
        this.availableSlotService = availableSlotService;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
        this.fixedAppointmentReservationService = fixedAppointmentReservationService;
        this.fixedSeriesRepository = fixedSeriesRepository;
        this.fixedExceptions = fixedExceptions;
        this.availabilityInterestRepository = availabilityInterestRepository;
    }

    private BarberEntity findBarber(UUID barberId) {
        return barberRepository.findById(barberId)
                .orElseThrow(() ->
                        new NotFoundException(
                                "Barbeiro não encontrado."
                        ));
    }

    private AppointmentEntity findAppointment(
            UUID appointmentId,
            UUID barberId) {

        return appointmentRepository
                .findByIdAndBarberId(appointmentId, barberId)
                .orElseThrow(() ->
                        new NotFoundException(
                                "Agendamento não encontrado."
                        ));
    }

    public DashboardSummaryResponse getDashboardSummary(
            UUID barberId,
            LocalDate startDate,
            LocalDate endDate) {

        if (startDate.isAfter(endDate)) {
            throw new BusinessException("A data inicial não pode ser posterior à data final.");
        }

        findBarber(barberId);
        List<AppointmentEntity> appointments = appointmentRepository
                .findByBarberIdAndAppointmentDateTimeBetween(
                        barberId,
                        startDate.atStartOfDay(),
                        endDate.atTime(LocalTime.MAX)
                )
                .stream()
                .filter(appointment -> appointment.getStatus() != AppointmentStatus.CANCELED)
                .toList();

        BigDecimal scheduledValue = appointments.stream()
                .map(AppointmentEntity::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new DashboardSummaryResponse(
                barberId,
                startDate,
                endDate,
                appointments.size(),
                scheduledValue
        );
    }

    private void validateAvailability(
            UUID barberId,
            LocalDateTime appointmentDateTime) {

        validateAvailability(
                barberId,
                appointmentDateTime,
                null
        );
    }

    @Transactional
    public void validateAvailabilityIgnoringAppointment(
            UUID barberId,
            LocalDateTime appointmentDateTime,
            UUID ignoredAppointmentId) {

        validateAvailability(
                barberId,
                appointmentDateTime,
                ignoredAppointmentId
        );
    }

    @Transactional
    public void lockAvailabilitySchedule(UUID barberId) {
        weeklyScheduleService.lockSchedule(barberId);
    }

    private void validateAvailability(
            UUID barberId,
            LocalDateTime appointmentDateTime,
            UUID ignoredAppointmentId) {

        validateAvailability(barberId, appointmentDateTime, ignoredAppointmentId, null);
    }

    private void validateAvailability(
            UUID barberId,
            LocalDateTime appointmentDateTime,
            UUID ignoredAppointmentId,
            UUID ignoredFixedSeriesId) {

        validateAvailability(barberId, appointmentDateTime, ignoredAppointmentId, ignoredFixedSeriesId, true);
    }

    private void validateAvailability(
            UUID barberId,
            LocalDateTime appointmentDateTime,
            UUID ignoredAppointmentId,
            UUID ignoredFixedSeriesId,
            boolean checkFixedSeriesReservations) {

        weeklyScheduleService.lockSchedule(barberId);
        validateBookingWindow(barberId, appointmentDateTime);

        int intervalMinutes = weeklyScheduleService.getReservationDurationMinutes(barberId, appointmentDateTime);

        if (!weeklyScheduleService.isExtraSlot(barberId, appointmentDateTime)) {
            weeklyScheduleService.validateWorkingDay(barberId, appointmentDateTime.getDayOfWeek());
            weeklyScheduleService.validateWorkingHours(barberId, appointmentDateTime);
        }

        scheduleBlockService.validateIntervalNotBlocked(
                barberId,
                appointmentDateTime,
                intervalMinutes
        );

        LocalDateTime appointmentEnd =
                appointmentDateTime.plusMinutes(intervalMinutes);

        LocalDateTime searchStart = appointmentDateTime.minusDays(1);

        List<AppointmentEntity> appointments =
                appointmentRepository
                        .findByBarberIdAndAppointmentDateTimeBetween(
                                barberId,
                                searchStart,
                                appointmentEnd
                        );

        boolean hasConflict = appointments.stream()
                .filter(existing -> ignoredAppointmentId == null || !ignoredAppointmentId.equals(existing.getId()))
                .anyMatch(existing -> appointmentOverlaps(existing, appointmentDateTime, appointmentEnd));

        if (hasConflict) {
            throw new BusinessException(
                    "Horário indisponível."
            );
        }

        if (checkFixedSeriesReservations
                && fixedAppointmentReservationService != null
                && fixedAppointmentReservationService.hasConflict(
                    barberId, appointmentDateTime, appointmentEnd, ignoredFixedSeriesId)) {
            throw new BusinessException("Horário reservado para um cliente fixo.");
        }
    }

    private void validateBookingWindow(
            UUID barberId,
            LocalDateTime appointmentDateTime) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (!appointmentDateTime.isAfter(now)) {
            throw new BusinessException("O horário do agendamento deve estar no futuro.");
        }

        int maxBookingDays = weeklyScheduleService.getMaxBookingDays(barberId);
        if (appointmentDateTime.toLocalDate()
                .isAfter(now.toLocalDate().plusDays(maxBookingDays))) {
            throw new BusinessException("O agendamento excede a janela permitida.");
        }
    }

    public List<LocalTime> getAvailableSlots(UUID barberId, LocalDate date) {
        var schedule = weeklyScheduleService.getSchedule(barberId, date.getDayOfWeek());
        var dateExtras = weeklyScheduleService.getExtraSlots(barberId, date);
        List<LocalTime> candidates = candidateSlots(barberId, date, schedule, dateExtras);
        var extraByTime = dateExtras.stream().collect(Collectors.toMap(
                extra -> extra.getSlotDateTime().toLocalTime(), extra -> extra));
        var blocks = scheduleBlockService.findBlocksByDate(barberId, date);
        var appointments = appointmentsForDate(barberId, date);
        var fixedReservations = fixedAppointmentReservationService == null ? List.<FixedAppointmentReservationService.Reservation>of()
                : fixedAppointmentReservationService.reservations(barberId, date.minusDays(1), date, null);
        LocalDateTime now = LocalDateTime.now(clock);
        if (date.isAfter(now.toLocalDate().plusDays(weeklyScheduleService.getMaxBookingDays(barberId))))
            return List.of();
        return candidates.stream().filter(time -> {
            LocalDateTime start = date.atTime(time);
            var extra = extraByTime.get(time);
            int duration = extra == null ? schedule.getDefaultDurationMinutes() : extra.getDurationMinutes();
            LocalDateTime end = start.plusMinutes(duration);
            return start.isAfter(now)
                    && blocks.stream().noneMatch(b -> overlaps(start, end, b.getStartDateTime(), b.getEndDateTime()))
                    && fixedReservations.stream().noneMatch(r -> overlaps(start, end, r.start(), r.end()))
                    && appointments.stream().noneMatch(a -> appointmentOverlaps(a, start, end));
        }).toList();
    }

    @Transactional
    public void publishAvailableSlotIfFree(UUID barberId, LocalDateTime dateTime) {
        weeklyScheduleService.lockSchedule(barberId);
        if (!getAvailableSlots(barberId, dateTime.toLocalDate()).contains(dateTime.toLocalTime())) return;
        BarberEntity barber = findBarber(barberId);
        registerAndPublishAvailableSlot(barber, dateTime);
    }

    private void registerAndPublishAvailableSlot(BarberEntity barber, LocalDateTime dateTime) {
        AvailableSlotService.AvailabilityRegistration registration =
                availableSlotService.registerAvailableSlot(barber, dateTime);
        publishAvailabilityTransition(barber, dateTime, registration);
    }

    private void publishAvailabilityTransition(BarberEntity barber, LocalDateTime dateTime,
                                                AvailableSlotService.AvailabilityRegistration registration) {
        if (registration.becameAvailable()) {
            eventPublisher.publishEvent(new AvailableSlotCreatedEvent(
                    barber.getId(), dateTime, registration.slot().getId()));
        }
    }

    private List<LocalTime> candidateSlots(UUID barberId, LocalDate date, WeeklyScheduleEntity schedule,
            List<ScheduleExtraSlotEntity> dateExtras) {
        var slots = new java.util.TreeSet<LocalTime>();
        if (schedule.isWorkingDay()) slots.addAll(weeklyScheduleService.getSlots(barberId, date.getDayOfWeek()));
        dateExtras.forEach(e -> slots.add(e.getSlotDateTime().toLocalTime()));
        return List.copyOf(slots);
    }

    private List<AppointmentEntity> appointmentsForDate(UUID barberId, LocalDate date) {
        return appointmentRepository.findByBarberIdAndAppointmentDateTimeBetween(
                barberId, date.minusDays(1).atStartOfDay(), date.plusDays(2).atStartOfDay());
    }

    private boolean appointmentOverlaps(AppointmentEntity appointment, LocalDateTime start, LocalDateTime end) {
        LocalDateTime existing = appointment.getAppointmentDateTime();
        return appointment.getStatus() != AppointmentStatus.CANCELED && overlaps(start, end, existing,
                existing.plusMinutes(appointment.getReservedDurationMinutes()));
    }

    @Transactional(readOnly = true)
    public DailyAgendaResponse getDailyAgenda(
            UUID barberId,
            LocalDate date) {

        findBarber(barberId);

        WeeklyScheduleEntity schedule =
                weeklyScheduleService.getSchedule(
                        barberId,
                        date.getDayOfWeek()
                );

        var standardSlots = schedule.isWorkingDay()
                ? weeklyScheduleService.getSlots(barberId, date.getDayOfWeek()) : List.<LocalTime>of();
        var dateExtras = weeklyScheduleService.getExtraSlots(barberId, date);
        var allSlots = new java.util.TreeSet<>(candidateSlots(barberId, date, schedule, dateExtras));
        var appointments = appointmentsForDate(barberId, date);
        appointments.stream().filter(a -> a.getStatus() != AppointmentStatus.CANCELED
                && a.getAppointmentDateTime().toLocalDate().equals(date))
                .forEach(a -> allSlots.add(a.getAppointmentDateTime().toLocalTime()));
        var extras = dateExtras.stream()
                .collect(Collectors.toMap(e -> e.getSlotDateTime().toLocalTime(), e -> e));

        Map<LocalDateTime, AppointmentEntity> appointmentsByDateTime =
                appointments.stream()
                        .filter(appointment ->
                                appointment.getStatus()
                                        != AppointmentStatus.CANCELED)
                        .collect(Collectors.toMap(
                                AppointmentEntity::getAppointmentDateTime,
                                appointment -> appointment,
                                (first, ignored) -> first
                        ));

        List<ScheduleBlockEntity> blocks =
                scheduleBlockService.findBlocksByDate(
                        barberId,
                        date
                );

        List<DailyAgendaSlotResponse> slots = allSlots.stream().map(slotTime -> {
            LocalDateTime at = date.atTime(slotTime);
            AppointmentEntity occupied = appointmentsByDateTime.get(at);
            var extra = extras.get(slotTime);
            int effectiveDuration = occupied != null ? occupied.getReservedDurationMinutes()
                    : extra != null ? extra.getDurationMinutes() : schedule.getDefaultDurationMinutes();
            return dailyAgendaSlot(date, slotTime, effectiveDuration, appointmentsByDateTime, blocks)
                    .withScheduleDetails(extra == null ? null : extra.getId(), effectiveDuration, standardSlots.contains(slotTime));
        }).toList();

        return new DailyAgendaResponse(
                barberId,
                date,
                schedule.isWorkingDay() || !allSlots.isEmpty(),
                slots
        );
    }

    @Transactional(readOnly = true)
    public Optional<DailyAgendaSlotResponse> findNextScheduledAppointment(
            UUID barberId,
            LocalDateTime now) {

        findBarber(barberId);

        return appointmentRepository
                .findFirstByBarberIdAndStatusAndAppointmentDateTimeAfterOrderByAppointmentDateTimeAsc(
                        barberId,
                        AppointmentStatus.SCHEDULED,
                        now
                )
                .map(appointment -> dailyAgendaOccupiedSlot(
                        appointment.getAppointmentDateTime(),
                        appointment
                ));
    }

    private DailyAgendaSlotResponse dailyAgendaSlot(
            LocalDate date,
            LocalTime slotTime,
            int intervalMinutes,
            Map<LocalDateTime, AppointmentEntity> appointmentsByDateTime,
            List<ScheduleBlockEntity> blocks) {

        LocalDateTime slotDateTime =
                LocalDateTime.of(
                        date,
                        slotTime
                );

        AppointmentEntity appointment =
                appointmentsByDateTime.get(slotDateTime);

        if (appointment != null) {
            return dailyAgendaOccupiedSlot(
                    slotDateTime,
                    appointment
            );
        }

        boolean conflict = appointmentsByDateTime.values().stream().anyMatch(a ->
                appointmentOverlaps(a, slotDateTime, slotDateTime.plusMinutes(intervalMinutes)));
        if (conflict) return DailyAgendaSlotResponse.blocked(slotDateTime, null);

        Optional<ScheduleBlockEntity> block =
                blocks.stream()
                        .filter(candidate ->
                                overlaps(
                                        slotDateTime,
                                        slotDateTime.plusMinutes(intervalMinutes),
                                        candidate.getStartDateTime(),
                                        candidate.getEndDateTime()
                                ))
                        .findFirst();

        if (block.isPresent()) {
            return DailyAgendaSlotResponse.blocked(
                    slotDateTime,
                    new DailyAgendaBlockSummary(
                            block.get().getId(),
                            block.get().getStartDateTime(),
                            block.get().getEndDateTime(),
                            block.get().getReason()
                    )
            );
        }

        return DailyAgendaSlotResponse.free(slotDateTime);
    }

    private DailyAgendaSlotResponse dailyAgendaOccupiedSlot(
            LocalDateTime slotDateTime,
            AppointmentEntity appointment) {

        CustomerEntity customer =
                appointment.getCustomer();

        List<DailyAgendaServiceSummary> services =
                appointment.getServices()
                        .stream()
                        .map(service -> new DailyAgendaServiceSummary(
                                service.getId(),
                                service.getName()
                        ))
                        .toList();

        return DailyAgendaSlotResponse.occupied(
                slotDateTime,
                appointment.getId(),
                appointment.getStatus(),
                new DailyAgendaCustomerSummary(
                        customer.getId(),
                        customer.getName()
                ),
                services,
                appointment.getTotalPrice()
        ).withScheduleDetails(null, appointment.getReservedDurationMinutes(), false)
                .withFixedAppointment(appointment.getFixedAppointmentSeriesId() != null);
    }

    private boolean overlaps(
            LocalDateTime firstStart,
            LocalDateTime firstEnd,
            LocalDateTime secondStart,
            LocalDateTime secondEnd) {

        return firstStart.isBefore(secondEnd)
                && firstEnd.isAfter(secondStart);
    }

    private boolean isInsideBreak(
            WeeklyScheduleEntity schedule,
            LocalTime slotTime) {

        if (schedule.getBreakStartTime() == null
                || schedule.getBreakEndTime() == null) {
            return false;
        }

        return !slotTime.isBefore(
                schedule.getBreakStartTime())
                && slotTime.isBefore(
                schedule.getBreakEndTime());
    }

    private int getAppointmentIntervalMinutes(
            DayOfWeek dayOfWeek) {

        return WeeklyScheduleService.intervalMinutes(dayOfWeek);
    }

    @Transactional
    public AppointmentResponse create(
            UUID barberId,
            CreateAppointmentRequest request) {

        return appointmentMapper.toResponse(
                createEntity(
                        barberId,
                        request,
                        false
                )
        );
    }

    @Transactional
    public PublicAppointmentResponse createPublic(
            UUID barberId,
            CreateAppointmentRequest request) {

        return appointmentMapper.toPublicResponse(
                createEntity(
                        barberId,
                        request,
                        true
                )
        );
    }

    private AppointmentEntity createEntity(
            UUID barberId,
            CreateAppointmentRequest request,
            boolean generateCancelToken) {

        return createEntity(barberId, request, generateCancelToken, null, null);
    }

    private AppointmentEntity createEntity(
            UUID barberId,
            CreateAppointmentRequest request,
            boolean generateCancelToken,
            UUID fixedSeriesId,
            LocalDate originalOccurrenceDate) {

        return createEntity(barberId, request, generateCancelToken, fixedSeriesId,
                originalOccurrenceDate, true);
    }

    private AppointmentEntity createEntity(
            UUID barberId,
            CreateAppointmentRequest request,
            boolean generateCancelToken,
            UUID fixedSeriesId,
            LocalDate originalOccurrenceDate,
            boolean checkFixedSeriesReservations) {

        BarberEntity barber =
                findBarber(barberId);

        CustomerEntity customer =
                customerRepository.findById(
                                request.getCustomerId()
                        )
                        .orElseThrow(() ->
                                new NotFoundException(
                                        "Cliente não encontrado."
                                ));

        List<ServiceEntity> services = findServices(request.getServiceIds());

        validateOwnership(barber, customer, services);

        validateAvailability(barberId, request.getAppointmentDateTime(), null, fixedSeriesId,
                checkFixedSeriesReservations);

        AppointmentEntity entity =
                appointmentMapper.toEntity(
                        request,
                        customer,
                        barber,
                        services,
                        totalPrice(services)
                );
        entity.setReservedDurationMinutes(weeklyScheduleService.getReservationDurationMinutes(barberId,
                request.getAppointmentDateTime()));
        entity.setFixedAppointmentSeriesId(fixedSeriesId);
        entity.setFixedOriginalOccurrenceDate(originalOccurrenceDate);

        if (generateCancelToken) {
            entity.setCancelToken(
                    UUID.randomUUID().toString()
            );
        }

        return saveScheduledAppointment(entity);
    }

    @Transactional
    public AppointmentResponse createFixedOccurrence(UUID barberId, UUID customerId,
                                                     List<UUID> serviceIds,
                                                     LocalDateTime appointmentDateTime,
                                                     UUID seriesId,
                                                     LocalDate originalOccurrenceDate) {
        return createFixedOccurrence(barberId, customerId, serviceIds, appointmentDateTime,
                seriesId, originalOccurrenceDate, false);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AppointmentResponse createFixedOccurrenceAfterSeriesValidation(UUID barberId, UUID customerId,
                                                                           List<UUID> serviceIds,
                                                                           LocalDateTime appointmentDateTime,
                                                                           UUID seriesId,
                                                                           LocalDate originalOccurrenceDate) {
        return createFixedOccurrence(barberId, customerId, serviceIds, appointmentDateTime,
                seriesId, originalOccurrenceDate, true);
    }

    private AppointmentResponse createFixedOccurrence(UUID barberId, UUID customerId,
                                                       List<UUID> serviceIds,
                                                       LocalDateTime appointmentDateTime,
                                                       UUID seriesId,
                                                       LocalDate originalOccurrenceDate,
                                                       boolean seriesConflictsAlreadyValidated) {
        if (seriesId == null || originalOccurrenceDate == null) {
            throw new BusinessException("A ocorrência fixa precisa pertencer a uma série.");
        }
        CreateAppointmentRequest request = new CreateAppointmentRequest();
        request.setCustomerId(customerId);
        request.setServiceIds(serviceIds);
        request.setAppointmentDateTime(appointmentDateTime);
        AppointmentEntity appointment = createEntity(barberId, request, false, seriesId,
                originalOccurrenceDate, !seriesConflictsAlreadyValidated);
        return appointmentMapper.toResponse(appointment);
    }

    @Transactional
    public AppointmentResponse moveFixedOccurrence(UUID barberId, UUID appointmentId, UUID seriesId,
                                                    LocalDate originalDate, LocalDateTime replacementDateTime) {
        AppointmentEntity current = appointmentRepository.findByIdForUpdate(appointmentId)
                .filter(a -> seriesId.equals(a.getFixedAppointmentSeriesId()))
                .orElseThrow(() -> new NotFoundException("Ocorrência fixa não encontrada."));
        return moveFixedOccurrence(barberId, appointmentId, seriesId, originalDate, originalDate,
                replacementDateTime, current.getServices().stream().map(ServiceEntity::getId).toList());
    }

    @Transactional
    public AppointmentResponse moveFixedOccurrence(UUID barberId, UUID appointmentId, UUID seriesId,
                                                    LocalDate oldOriginalDate, LocalDate newOriginalDate,
                                                    LocalDateTime replacementDateTime, List<UUID> serviceIds) {
        if (seriesId == null || oldOriginalDate == null || newOriginalDate == null
                || replacementDateTime == null || serviceIds == null || serviceIds.isEmpty()) {
            throw new BusinessException("A ocorrência fixa está incompleta.");
        }
        weeklyScheduleService.lockSchedule(barberId);
        AppointmentEntity appointment = appointmentRepository.findByIdForUpdate(appointmentId)
                .filter(a -> barberId.equals(a.getBarber().getId())
                        && seriesId.equals(a.getFixedAppointmentSeriesId())
                        && oldOriginalDate.equals(a.getFixedOriginalOccurrenceDate()))
                .orElseThrow(() -> new NotFoundException("Ocorrência fixa não encontrada."));
        if (appointment.getStatus() != AppointmentStatus.SCHEDULED) {
            throw new BusinessException("Somente uma ocorrência agendada pode ser alterada.");
        }
        validateAvailability(barberId, replacementDateTime, appointmentId, seriesId);
        List<ServiceEntity> nextServices = findServices(serviceIds);
        validateOwnership(appointment.getBarber(), appointment.getCustomer(), nextServices);
        appointment.setAppointmentDateTime(replacementDateTime);
        appointment.setFixedOriginalOccurrenceDate(newOriginalDate);
        appointment.setServices(nextServices);
        appointment.setTotalPrice(totalPrice(nextServices));
        appointment.setReservedDurationMinutes(
                weeklyScheduleService.getReservationDurationMinutes(barberId, replacementDateTime));
        return appointmentMapper.toResponse(saveScheduledAppointment(appointment));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void detachFixedOccurrence(UUID barberId, UUID appointmentId, UUID seriesId, LocalDate originalDate) {
        AppointmentEntity appointment = appointmentRepository.findByIdForUpdate(appointmentId)
                .filter(a -> barberId.equals(a.getBarber().getId())
                        && seriesId.equals(a.getFixedAppointmentSeriesId())
                        && originalDate.equals(a.getFixedOriginalOccurrenceDate()))
                .orElseThrow(() -> new NotFoundException("Ocorrência fixa não encontrada."));
        if (appointment.getStatus() != AppointmentStatus.SCHEDULED) {
            throw new BusinessException("Somente uma ocorrência agendada pode ser preservada fora da série.");
        }
        appointment.setFixedAppointmentSeriesId(null);
        appointment.setFixedOriginalOccurrenceDate(null);
        appointmentRepository.saveAndFlush(appointment);
    }

    /** Temporarily releases the unique series/date identity while a future series edit is applied. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearFixedOccurrenceIdentity(UUID barberId, UUID appointmentId, UUID seriesId,
                                             LocalDate originalDate) {
        AppointmentEntity appointment = appointmentRepository.findByIdForUpdate(appointmentId)
                .filter(a -> barberId.equals(a.getBarber().getId())
                        && seriesId.equals(a.getFixedAppointmentSeriesId())
                        && originalDate.equals(a.getFixedOriginalOccurrenceDate()))
                .orElseThrow(() -> new NotFoundException("Ocorrência fixa não encontrada."));
        if (appointment.getStatus() != AppointmentStatus.SCHEDULED) {
            throw new BusinessException("Somente uma ocorrência agendada pode ser preservada na edição da série.");
        }
        appointment.setFixedAppointmentSeriesId(null);
        appointment.setFixedOriginalOccurrenceDate(null);
        appointmentRepository.saveAndFlush(appointment);
    }

    /** Reassociates a preserved appointment after its whole series was validated under the schedule lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public AppointmentResponse moveDetachedFixedOccurrenceAfterSeriesValidation(
            UUID barberId, UUID appointmentId, UUID seriesId, LocalDate newOriginalDate,
            LocalDateTime replacementDateTime, List<UUID> serviceIds) {
        if (seriesId == null || newOriginalDate == null || replacementDateTime == null
                || serviceIds == null || serviceIds.isEmpty()) {
            throw new BusinessException("A ocorrência fixa está incompleta.");
        }
        AppointmentEntity appointment = appointmentRepository.findByIdForUpdate(appointmentId)
                .filter(a -> barberId.equals(a.getBarber().getId())
                        && a.getFixedAppointmentSeriesId() == null
                        && a.getFixedOriginalOccurrenceDate() == null)
                .orElseThrow(() -> new NotFoundException("Agendamento preservado não encontrado."));
        if (appointment.getStatus() != AppointmentStatus.SCHEDULED) {
            throw new BusinessException("Somente um agendamento confirmado pode acompanhar a edição futura.");
        }
        List<ServiceEntity> nextServices = findServices(serviceIds);
        validateOwnership(appointment.getBarber(), appointment.getCustomer(), nextServices);
        appointment.setAppointmentDateTime(replacementDateTime);
        appointment.setFixedAppointmentSeriesId(seriesId);
        appointment.setFixedOriginalOccurrenceDate(newOriginalDate);
        appointment.setServices(nextServices);
        appointment.setTotalPrice(totalPrice(nextServices));
        appointment.setReservedDurationMinutes(
                weeklyScheduleService.getReservationDurationMinutes(barberId, replacementDateTime));
        return appointmentMapper.toResponse(saveScheduledAppointment(appointment));
    }

    private List<ServiceEntity> findServices(List<UUID> serviceIds) {
        if (serviceIds.size() != new LinkedHashSet<>(serviceIds).size()) {
            throw new BusinessException("Serviços não podem se repetir.");
        }

        return serviceIds.stream()
                .map(serviceId -> serviceRepository.findById(serviceId)
                        .orElseThrow(() -> new NotFoundException("Serviço não encontrado.")))
                .toList();
    }

    private void validateOwnership(BarberEntity barber, CustomerEntity customer, List<ServiceEntity> services) {
        UUID barbershopId = barber.getBarbershop().getId();
        if (!barbershopId.equals(customer.getBarbershop().getId())
                || services.stream().anyMatch(service -> !barbershopId.equals(service.getBarbershop().getId()))) {
            throw new BusinessException("Cliente e serviços devem pertencer à mesma barbearia do barbeiro.");
        }
    }

    private BigDecimal totalPrice(List<ServiceEntity> services) {
        return services.stream()
                .map(ServiceEntity::getPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public List<AppointmentResponse> findAll(
            UUID barberId) {

        BarberEntity barber =
                findBarber(barberId);

        List<AppointmentEntity> appointments =
                appointmentRepository.findByBarberId(
                        barber.getId()
                );

        return appointments.stream()
                .map(appointmentMapper::toResponse)
                .collect(Collectors.toList());
    }

    public List<PublicAppointmentResponse> findPublicByCustomerId(UUID customerId) {
        return appointmentRepository.findByCustomerIdOrderByAppointmentDateTimeDesc(customerId)
                .stream()
                .map(appointmentMapper::toPublicResponse)
                .toList();
    }

    public List<PublicAppointmentResponse> findPublicByIds(Collection<UUID> appointmentIds, UUID barberId) {
        if (appointmentIds.isEmpty()) {
            return List.of();
        }
        return appointmentRepository.findAllByIdInAndBarberIdOrderByAppointmentDateTimeAsc(appointmentIds, barberId)
                .stream()
                .map(appointmentMapper::toPublicResponse)
                .toList();
    }

    @Transactional
    public void cancelPublicById(UUID barberId, UUID appointmentId) {
        cancel(barberId, appointmentId, null);
    }

    public AppointmentResponse findById(
            UUID barberId,
            UUID appointmentId) {

        BarberEntity barber =
                findBarber(barberId);

        AppointmentEntity appointment =
                findAppointment(
                        appointmentId,
                        barber.getId()
                );

        return appointmentMapper.toResponse(
                appointment
        );
    }

    @Transactional
    public AppointmentResponse update(
            UUID barberId,
            UUID appointmentId,
            UpdateAppointmentRequest request) {

        BarberEntity barber =
                findBarber(barberId);

        weeklyScheduleService.lockSchedule(barber.getId());
        AppointmentEntity appointment =
                appointmentRepository.findByIdForUpdate(appointmentId)
                        .filter(a -> a.getBarber().getId().equals(barber.getId()))
                        .orElseThrow(() -> new NotFoundException("Agendamento não encontrado."));

        if (appointment.getFixedAppointmentSeriesId() != null) {
            throw new BusinessException("Altere esta ocorrência pela gestão de clientes fixos.");
        }

        CustomerEntity customer =
                customerRepository.findById(
                                request.getCustomerId()
                        )
                        .orElseThrow(() ->
                                new NotFoundException(
                                        "Cliente não encontrado."
                                ));

        List<ServiceEntity> services = findServices(request.getServiceIds());

        validateOwnership(barber, customer, services);

        boolean keepsAppointmentTime = appointment.getAppointmentDateTime().equals(request.getAppointmentDateTime());
        if (!keepsAppointmentTime) {
            validateAvailabilityIgnoringAppointment(barberId, request.getAppointmentDateTime(), appointment.getId());
        }

        appointmentMapper.updateEntity(
                appointment,
                request,
                customer,
                services,
                totalPrice(services)
        );
        if (!keepsAppointmentTime) {
            appointment.setReservedDurationMinutes(weeklyScheduleService.getReservationDurationMinutes(barberId,
                    request.getAppointmentDateTime()));
        }

        AppointmentEntity updatedEntity = saveScheduledAppointment(appointment);

        return appointmentMapper.toResponse(
                updatedEntity
        );
    }

    @Transactional
    public void delete(
            UUID barberId,
            UUID appointmentId) {
        cancel(barberId, appointmentId, null);
    }

    public AppointmentResponse updateStatus(
            UUID barberId,
            UUID appointmentId,
            AppointmentStatus status) {

        BarberEntity barber = findBarber(barberId);
        AppointmentEntity appointment = findAppointment(appointmentId, barber.getId());

        if (appointment.getStatus() != AppointmentStatus.SCHEDULED) {
            throw new BusinessException(
                    "Somente agendamentos pendentes podem ter o status alterado."
            );
        }

        if (status != AppointmentStatus.COMPLETED && status != AppointmentStatus.NO_SHOW) {
            throw new BusinessException("Status de atendimento inválido.");
        }

        appointment.setStatus(status);
        return appointmentMapper.toResponse(appointmentRepository.save(appointment));
    }

    @Transactional
    public AppointmentEntity saveScheduledAppointment(AppointmentEntity appointment) {
        try {
            UUID barberId = appointment.getBarber().getId();
            weeklyScheduleService.lockSchedule(barberId);
            AppointmentEntity saved = appointmentRepository.saveAndFlush(appointment);
            availableSlotService.markBookedIfPresent(barberId, saved.getAppointmentDateTime());
            return saved;
        } catch (DataIntegrityViolationException exception) {
            if (isScheduledSlotConflict(exception)) {
                throw new BusinessException("Horário indisponível.", exception);
            }
            throw exception;
        }
    }

    public int reservationDurationMinutes(UUID barberId, LocalDateTime slotDateTime) {
        return weeklyScheduleService.getReservationDurationMinutes(barberId, slotDateTime);
    }

    private boolean isScheduledSlotConflict(DataIntegrityViolationException exception) {
        Throwable current = exception;
        while (current != null) {
            if (current.getMessage() != null
                    && current.getMessage().contains("ux_appointments_scheduled_slot")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    @Transactional
    public void cancelByToken(UUID token) {
        var reference = appointmentRepository.findCancellationReferenceByCancelToken(token.toString())
                .orElseThrow(() -> new NotFoundException("Agendamento não encontrado."));
        cancel(reference.getBarberId(), reference.getAppointmentId(), token.toString());
    }

    private void cancel(UUID barberId, UUID appointmentId, String expectedCancelToken) {
        findBarber(barberId);
        weeklyScheduleService.lockSchedule(barberId);
        AppointmentEntity appointment = appointmentRepository
                .findByIdAndBarberIdForUpdate(appointmentId, barberId)
                .orElseThrow(() -> new NotFoundException("Agendamento não encontrado."));
        if (expectedCancelToken != null && !expectedCancelToken.equals(appointment.getCancelToken())) {
            throw new NotFoundException("Agendamento não encontrado.");
        }
        if (appointment.getStatus() == AppointmentStatus.CANCELED) {
            throw new BusinessException("Agendamento já está cancelado.");
        }

        BarberEntity barber = appointment.getBarber();
        LocalDateTime canceledDateTime = appointment.getAppointmentDateTime();
        if (availabilityInterestRepository != null) {
            List<AvailabilityInterestEntity> activeInterests = availabilityInterestRepository
                    .findByAppointmentIdAndStatusForUpdate(appointmentId, AvailabilityInterestStatus.ACTIVE);
            activeInterests.forEach(interest -> interest.setStatus(AvailabilityInterestStatus.CANCELED));
            availabilityInterestRepository.saveAll(activeInterests);
        }
        appointment.setStatus(AppointmentStatus.CANCELED);
        appointmentRepository.saveAndFlush(appointment);

        recordSkippedFixedOccurrence(appointment);
        if (getAvailableSlots(barberId, canceledDateTime.toLocalDate())
                .contains(canceledDateTime.toLocalTime())) {
            recordCancellationReleaseAndPublish(barber, canceledDateTime);
        }
    }

    private void recordCancellationReleaseAndPublish(BarberEntity barber, LocalDateTime dateTime) {
        AvailableSlotService.AvailabilityRegistration registration =
                availableSlotService.recordNewAvailability(barber, dateTime);
        publishAvailabilityTransition(barber, dateTime, registration);
    }

    private void recordSkippedFixedOccurrence(AppointmentEntity appointment) {
        UUID seriesId = appointment.getFixedAppointmentSeriesId();
        LocalDate originalDate = appointment.getFixedOriginalOccurrenceDate();
        if (seriesId == null || originalDate == null || fixedSeriesRepository == null || fixedExceptions == null) return;
        var series = fixedSeriesRepository.findById(seriesId).orElse(null);
        if (series == null) return;
        FixedAppointmentOccurrenceExceptionEntity exception = fixedExceptions
                .findBySeriesIdAndOriginalOccurrenceDate(seriesId, originalDate)
                .orElseGet(() -> {
                    FixedAppointmentOccurrenceExceptionEntity created = new FixedAppointmentOccurrenceExceptionEntity();
                    created.setSeries(series);
                    created.setOriginalOccurrenceDate(originalDate);
                    created.setCreatedAt(LocalDateTime.now(clock));
                    return created;
                });
        exception.setExceptionType(FixedAppointmentExceptionType.SKIPPED);
        exception.setReplacementDateTime(null);
        exception.setAppointment(appointment);
        exception.setUpdatedAt(LocalDateTime.now(clock));
        fixedExceptions.save(exception);
    }
}
