package com.barbersaas.availabilityinterest.service;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.appointments.service.AppointmentService;
import com.barbersaas.availableslot.entity.AvailableSlotEntity;
import com.barbersaas.availableslot.enums.AvailableSlotStatus;
import com.barbersaas.availableslot.repository.AvailableSlotRepository;
import com.barbersaas.availabilityinterest.dto.AcceptAvailabilityInterestRequest;
import com.barbersaas.availabilityinterest.dto.AvailabilityInterestResponse;
import com.barbersaas.availabilityinterest.dto.AvailabilityOpportunityResponse;
import com.barbersaas.availabilityinterest.dto.CreateAvailabilityInterestRequest;
import com.barbersaas.availabilityinterest.entity.AvailabilityInterestEntity;
import com.barbersaas.availabilityinterest.enums.AvailabilityInterestStatus;
import com.barbersaas.availabilityinterest.mapper.AvailabilityInterestMapper;
import com.barbersaas.availabilityinterest.repository.AvailabilityInterestRepository;
import com.barbersaas.customers.entity.CustomerEntity;
import com.barbersaas.customers.repository.CustomerRepository;
import com.barbersaas.customeraccess.entity.CustomerAccessSessionEntity;
import com.barbersaas.customeraccess.service.CustomerAccessDeniedException;
import com.barbersaas.customeraccess.service.CustomerAccessSessionService;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AvailabilityInterestService {

    private final AvailabilityInterestRepository availabilityInterestRepository;
    private final AppointmentRepository appointmentRepository;
    private final AvailableSlotRepository availableSlotRepository;
    private final CustomerRepository customerRepository;
    private final AvailabilityInterestMapper availabilityInterestMapper;
    private final AppointmentService appointmentService;
    private final CustomerAccessSessionService customerAccessSessionService;

    public AvailabilityInterestService(
            AvailabilityInterestRepository availabilityInterestRepository,
            AppointmentRepository appointmentRepository,
            AvailableSlotRepository availableSlotRepository,
            CustomerRepository customerRepository,
            AvailabilityInterestMapper availabilityInterestMapper,
            AppointmentService appointmentService,
            CustomerAccessSessionService customerAccessSessionService) {

        this.availabilityInterestRepository =
                availabilityInterestRepository;

        this.appointmentRepository =
                appointmentRepository;

        this.availableSlotRepository =
                availableSlotRepository;

        this.customerRepository =
                customerRepository;

        this.availabilityInterestMapper =
                availabilityInterestMapper;

        this.appointmentService =
                appointmentService;
        this.customerAccessSessionService = customerAccessSessionService;
    }

    @Transactional
    public AvailabilityInterestResponse createForSession(String sessionToken, UUID customerId,
                                                         CreateAvailabilityInterestRequest request) {
        CustomerAccessSessionEntity session = requireCustomerSession(sessionToken, customerId);
        customerAccessSessionService.requireAppointmentAccess(session.getId(), request.getAppointmentId());
        return create(customerId, request);
    }

    @Transactional
    public AvailabilityInterestResponse findByIdForSession(String sessionToken, UUID customerId, UUID interestId) {
        authorizeInterest(sessionToken, customerId, interestId);
        return findById(customerId, interestId);
    }

    @Transactional
    public java.util.Optional<AvailabilityInterestResponse> findActiveForSession(String sessionToken,
                                                                                 UUID customerId,
                                                                                 UUID appointmentId) {
        CustomerAccessSessionEntity session = requireCustomerSession(sessionToken, customerId);
        customerAccessSessionService.requireAppointmentAccess(session.getId(), appointmentId);
        return findActive(customerId, appointmentId);
    }

    @Transactional
    public void cancelForSession(String sessionToken, UUID customerId, UUID interestId) {
        authorizeInterest(sessionToken, customerId, interestId);
        cancel(customerId, interestId);
    }

    @Transactional
    public AvailabilityInterestResponse acceptForSession(String sessionToken, UUID customerId, UUID interestId,
                                                         AcceptAvailabilityInterestRequest request) {
        authorizeInterest(sessionToken, customerId, interestId);
        return accept(customerId, interestId, request);
    }

    @Transactional
    public List<AvailabilityOpportunityResponse> findOpportunitiesForSession(String sessionToken,
                                                                              UUID customerId,
                                                                              UUID interestId) {
        authorizeInterest(sessionToken, customerId, interestId);
        return findOpportunities(customerId, interestId);
    }

    private CustomerAccessSessionEntity requireCustomerSession(String token, UUID requestedCustomerId) {
        CustomerAccessSessionEntity session = customerAccessSessionService.requireActiveAnywhere(token);
        if (!session.getCustomerId().equals(requestedCustomerId)) {
            throw new CustomerAccessDeniedException();
        }
        return session;
    }

    private void authorizeInterest(String token, UUID requestedCustomerId, UUID interestId) {
        CustomerAccessSessionEntity session = requireCustomerSession(token, requestedCustomerId);
        AvailabilityInterestEntity interest = availabilityInterestRepository.findById(interestId)
                .orElseThrow(CustomerAccessDeniedException::new);
        if (!interest.getCustomer().getId().equals(session.getCustomerId())) {
            throw new CustomerAccessDeniedException();
        }
        customerAccessSessionService.requireAppointmentAccess(session.getId(), interest.getAppointment().getId());
    }

    public AvailabilityInterestResponse create(
            UUID customerId,
            CreateAvailabilityInterestRequest request) {

        CustomerEntity customer =
                customerRepository.findById(customerId)
                        .orElseThrow(() ->
                                new NotFoundException(
                                        "Cliente não encontrado."
                                )
                        );

        AppointmentEntity appointment =
                appointmentRepository.findById(
                                request.getAppointmentId()
                        )
                        .orElseThrow(() ->
                                new NotFoundException(
                                        "Agendamento não encontrado."
                                )
                        );

        validateAppointment(customer, appointment);
        validateTenantConsistency(customer, appointment);

        boolean alreadyExists =
                availabilityInterestRepository
                        .existsByCustomerIdAndAppointmentIdAndStatus(
                                customerId,
                                appointment.getId(),
                                AvailabilityInterestStatus.ACTIVE
                        );

        if (alreadyExists) {
            throw new BusinessException(
                    "Cliente já está aguardando uma vaga para este agendamento."
            );
        }

        AvailabilityInterestEntity entity =
                new AvailabilityInterestEntity(
                        customer,
                        appointment
                );

        AvailabilityInterestEntity savedEntity =
                availabilityInterestRepository.save(entity);

        return availabilityInterestMapper.toResponse(
                savedEntity
        );
    }

    public AvailabilityInterestResponse findById(
            UUID customerId,
            UUID interestId) {

        AvailabilityInterestEntity entity =
                availabilityInterestRepository.findById(
                                interestId
                        )
                        .orElseThrow(() ->
                                new NotFoundException(
                                        "Solicitação de antecipação não encontrada."
                                )
                        );

        if (!entity.getCustomer().getId().equals(customerId)) {
            throw new NotFoundException(
                    "Solicitação de antecipação não encontrada."
            );
        }

        return availabilityInterestMapper.toResponse(
                entity
        );
    }

    public java.util.Optional<AvailabilityInterestResponse> findActive(
            UUID customerId,
            UUID appointmentId) {

        return availabilityInterestRepository
                .findByCustomerIdAndAppointmentIdAndStatus(
                        customerId,
                        appointmentId,
                        AvailabilityInterestStatus.ACTIVE
                )
                .map(availabilityInterestMapper::toResponse);
    }

    public List<AvailabilityOpportunityResponse> findOpportunities(
            UUID customerId,
            UUID interestId) {

        AvailabilityInterestEntity interest =
                availabilityInterestRepository.findById(
                                interestId
                        )
                        .orElseThrow(() ->
                                new NotFoundException(
                                        "Solicitação de antecipação não encontrada."
                                )
                        );

        if (!interest.getCustomer().getId().equals(customerId)) {
            throw new BusinessException(
                    "A solicitação não pertence ao cliente."
            );
        }

        if (interest.getStatus() !=
                AvailabilityInterestStatus.ACTIVE) {

            return List.of();
        }

        AppointmentEntity appointment =
                interest.getAppointment();

        if (appointment.getStatus() != AppointmentStatus.SCHEDULED) {
            return List.of();
        }

        LocalDateTime now =
                LocalDateTime.now();

        if (!appointment.getAppointmentDateTime().isAfter(now)) {
            return List.of();
        }

        UUID barberId =
                appointment.getBarber().getId();

        return availableSlotRepository
                .findByBarberIdAndStatusAndAvailableDateTimeBetweenOrderByAvailableDateTimeAsc(
                        barberId,
                        AvailableSlotStatus.AVAILABLE,
                        now,
                        appointment.getAppointmentDateTime()
                )
                .stream()
                .filter(slot ->
                        isEligibleSlot(
                                interest,
                                appointment,
                                slot,
                                now
                        )
                )
                .filter(slot ->
                        isAvailableForAppointment(
                                appointment,
                                slot
                        )
                )
                .map(slot ->
                        new AvailabilityOpportunityResponse(
                                slot.getId(),
                                slot.getAvailableDateTime()
                        )
                )
                .collect(Collectors.toList());
    }

    public void cancel(
            UUID customerId,
            UUID interestId) {

        AvailabilityInterestEntity entity =
                availabilityInterestRepository.findById(
                                interestId
                        )
                        .orElseThrow(() ->
                                new NotFoundException(
                                        "Solicitação de antecipação não encontrada."
                                )
                        );

        if (!entity.getCustomer().getId().equals(customerId)) {
            throw new BusinessException(
                    "A solicitação não pertence ao cliente."
            );
        }

        if (entity.getStatus() !=
                AvailabilityInterestStatus.ACTIVE) {

            throw new BusinessException(
                    "A solicitação não está ativa."
            );
        }

        entity.setStatus(
                AvailabilityInterestStatus.CANCELED
        );

        availabilityInterestRepository.save(entity);
    }

    @Transactional
    public AvailabilityInterestResponse accept(
            UUID customerId,
            UUID interestId,
            AcceptAvailabilityInterestRequest request) {

        UUID slotBarberId = availableSlotRepository.findBarberIdById(request.getAvailableSlotId())
                .orElseThrow(() -> new NotFoundException("Vaga de antecipação não encontrada."));
        appointmentService.lockAvailabilitySchedule(slotBarberId);

        AvailabilityInterestEntity interest =
                availabilityInterestRepository.findByIdForUpdate(
                                interestId
                        )
                        .orElseThrow(() ->
                                new NotFoundException(
                                        "Solicitação de antecipação não encontrada."
                                )
                        );

        if (!interest.getCustomer().getId().equals(customerId)) {
            throw new BusinessException(
                    "A solicitação não pertence ao cliente."
            );
        }

        if (interest.getStatus() !=
                AvailabilityInterestStatus.ACTIVE) {

            throw new BusinessException(
                    "A solicitação não está ativa."
            );
        }

        AppointmentEntity appointment =
                appointmentRepository.findByIdForUpdate(
                                interest.getAppointment().getId()
                        )
                        .orElseThrow(() ->
                                new NotFoundException(
                                        "Agendamento não encontrado."
                                )
                        );

        if (appointment.getStatus() != AppointmentStatus.SCHEDULED) {
            throw new BusinessException(
                    "Agendamento não está ativo."
            );
        }

        UUID barberId =
                appointment.getBarber().getId();

        AvailableSlotEntity slot = availableSlotRepository.findByIdForUpdate(request.getAvailableSlotId())
                .orElseThrow(() -> new NotFoundException("Vaga de antecipação não encontrada."));
        if (slot.getStatus() != AvailableSlotStatus.AVAILABLE) {
            throw new BusinessException("Vaga de antecipação indisponível.");
        }
        if (!slot.getCreatedAt().isAfter(interest.getCreatedAt())) {
            throw new BusinessException("Vaga de antecipação indisponível.");
        }

        if (!slot.getBarber().getId().equals(barberId)) {
            throw new BusinessException(
                    "Vaga não pertence ao mesmo barbeiro do agendamento."
            );
        }

        LocalDateTime slotDateTime =
                slot.getAvailableDateTime();

        if (!slotDateTime.isBefore(
                appointment.getAppointmentDateTime())) {

            throw new BusinessException(
                    "Vaga não antecipa o agendamento."
            );
        }

        if (!slotDateTime.isAfter(LocalDateTime.now())) {
            throw new BusinessException(
                    "Vaga de antecipação não está mais no futuro."
            );
        }

        appointmentService.validateAvailabilityIgnoringAppointment(
                barberId,
                slotDateTime,
                appointment.getId()
        );

        slot.setStatus(AvailableSlotStatus.RESERVED);
        appointment.setAppointmentDateTime(slotDateTime);
        appointment.setReservedDurationMinutes(appointmentService.reservationDurationMinutes(barberId, slotDateTime));
        slot.setStatus(AvailableSlotStatus.BOOKED);
        interest.setStatus(AvailabilityInterestStatus.COMPLETED);

        appointmentService.saveScheduledAppointment(appointment);
        availableSlotRepository.save(slot);
        AvailabilityInterestEntity savedInterest =
                availabilityInterestRepository.save(interest);

        return availabilityInterestMapper.toResponse(savedInterest);
    }

    private void validateAppointment(
            CustomerEntity customer,
            AppointmentEntity appointment) {

        if (appointment.getFixedAppointmentSeriesId() != null) {
            throw new BusinessException("Agendamentos fixos não podem entrar na fila de antecipação.");
        }

        if (!appointment.getCustomer()
                .getId()
                .equals(customer.getId())) {

            throw new BusinessException(
                    "O agendamento não pertence ao cliente."
            );
        }

        if (appointment.getStatus() !=
                AppointmentStatus.SCHEDULED) {

            throw new BusinessException(
                    "Somente agendamentos ativos podem entrar na fila de antecipação."
            );
        }

        if (!appointment.getAppointmentDateTime()
                .isAfter(LocalDateTime.now())) {

            throw new BusinessException(
                    "Somente agendamentos futuros podem entrar na fila de antecipação."
            );
        }
    }

    private void validateTenantConsistency(
            CustomerEntity customer,
            AppointmentEntity appointment) {

        UUID customerBarbershopId = customer.getBarbershop() == null
                ? null
                : customer.getBarbershop().getId();
        UUID appointmentCustomerBarbershopId = appointment.getCustomer() == null
                || appointment.getCustomer().getBarbershop() == null
                ? null
                : appointment.getCustomer().getBarbershop().getId();
        UUID barberBarbershopId = appointment.getBarber() == null
                || appointment.getBarber().getBarbershop() == null
                ? null
                : appointment.getBarber().getBarbershop().getId();

        boolean servicesBelongToCustomerBarbershop = appointment.getServices() != null
                && appointment.getServices().stream().allMatch(service ->
                service != null
                        && service.getBarbershop() != null
                        && customerBarbershopId != null
                        && customerBarbershopId.equals(service.getBarbershop().getId()));

        if (customerBarbershopId == null
                || !customerBarbershopId.equals(appointmentCustomerBarbershopId)
                || !customerBarbershopId.equals(barberBarbershopId)
                || !servicesBelongToCustomerBarbershop) {
            throw new BusinessException(
                    "As entidades do agendamento devem pertencer à mesma barbearia."
            );
        }
    }

    private boolean isAvailableForAppointment(
            AppointmentEntity appointment,
            AvailableSlotEntity slot) {

        try {
            appointmentService.validateAvailabilityIgnoringAppointment(
                    appointment.getBarber().getId(),
                    slot.getAvailableDateTime(),
                    appointment.getId()
            );
            return true;
        } catch (BusinessException exception) {
            return false;
        }
    }

    private boolean isEligibleSlot(
            AvailabilityInterestEntity interest,
            AppointmentEntity appointment,
            AvailableSlotEntity slot,
            LocalDateTime now) {

        LocalDateTime slotDateTime =
                slot.getAvailableDateTime();

        return slot.getStatus() == AvailableSlotStatus.AVAILABLE
                && slot.getCreatedAt().isAfter(interest.getCreatedAt())
                && slot.getBarber().getId()
                .equals(appointment.getBarber().getId())
                && slotDateTime.isAfter(now)
                && slotDateTime.isBefore(
                appointment.getAppointmentDateTime()
        );
    }
}
