package com.barbersaas.customeraccess.service;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.barbers.repository.BarberRepository;
import com.barbersaas.customeraccess.dto.CustomerAccessRecoveryLinkResponse;
import com.barbersaas.customeraccess.dto.CustomerAppointmentForRecoveryResponse;
import com.barbersaas.customeraccess.entity.CustomerAccessRecoveryTokenAppointmentEntity;
import com.barbersaas.customeraccess.entity.CustomerAccessRecoveryTokenEntity;
import com.barbersaas.customeraccess.repository.CustomerAccessRecoveryTokenAppointmentRepository;
import com.barbersaas.customeraccess.repository.CustomerAccessRecoveryTokenRepository;
import com.barbersaas.customers.entity.CustomerEntity;
import com.barbersaas.customers.repository.CustomerRepository;
import com.barbersaas.exception.BusinessException;
import com.barbersaas.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
public class CustomerAccessRecoveryService {
    private static final Duration LINK_LIFETIME = Duration.ofMinutes(15);
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");

    private final CustomerRepository customers;
    private final BarberRepository barbers;
    private final AppointmentRepository appointments;
    private final CustomerAccessRecoveryTokenRepository recoveryTokens;
    private final CustomerAccessRecoveryTokenAppointmentRepository recoveryAppointments;
    private final CustomerAccessSessionService sessions;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public CustomerAccessRecoveryService(
            CustomerRepository customers,
            BarberRepository barbers,
            AppointmentRepository appointments,
            CustomerAccessRecoveryTokenRepository recoveryTokens,
            CustomerAccessRecoveryTokenAppointmentRepository recoveryAppointments,
            CustomerAccessSessionService sessions,
            Clock clock) {
        this.customers = customers;
        this.barbers = barbers;
        this.appointments = appointments;
        this.recoveryTokens = recoveryTokens;
        this.recoveryAppointments = recoveryAppointments;
        this.sessions = sessions;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CustomerAppointmentForRecoveryResponse> appointmentsForRecovery(
            UUID barberId, UUID barbershopId, UUID customerId) {
        barbers.findByIdAndBarbershopId(barberId, barbershopId)
                .orElseThrow(() -> new NotFoundException("Cliente ou agendamento não encontrado."));
        customers.findByIdAndBarbershopId(customerId, barbershopId)
                .orElseThrow(() -> new NotFoundException("Cliente ou agendamento não encontrado."));
        return appointments.findByCustomerIdAndBarberIdOrderByAppointmentDateTimeAsc(customerId, barberId)
                .stream()
                .map(appointment -> new CustomerAppointmentForRecoveryResponse(
                        appointment.getId(),
                        appointment.getAppointmentDateTime(),
                        appointment.getStatus(),
                        appointment.getServices().stream().map(service -> service.getName()).toList()))
                .toList();
    }

    public CustomerAccessRecoveryLinkResponse issueLink(
            UUID barberId,
            UUID barbershopId,
            UUID adminId,
            UUID customerId,
            Collection<UUID> requestedAppointmentIds) {
        if (requestedAppointmentIds == null || requestedAppointmentIds.isEmpty()
                || requestedAppointmentIds.size() > 50) {
            throw new BusinessException("Selecione de 1 a 50 agendamentos para recuperar.");
        }
        LinkedHashSet<UUID> appointmentIds = new LinkedHashSet<>(requestedAppointmentIds);
        if (appointmentIds.size() != requestedAppointmentIds.size()) {
            throw new BusinessException("A seleção contém agendamentos duplicados.");
        }

        barbers.findByIdAndBarbershopId(barberId, barbershopId)
                .orElseThrow(() -> new NotFoundException("Cliente ou agendamento não encontrado."));
        CustomerEntity customer = customers.findByIdAndBarbershopId(customerId, barbershopId)
                .orElseThrow(() -> new NotFoundException("Cliente ou agendamento não encontrado."));
        List<AppointmentEntity> selected = appointments
                .findAllByIdInAndBarberIdOrderByAppointmentDateTimeAsc(appointmentIds, barberId);
        if (selected.size() != appointmentIds.size()
                || selected.stream().anyMatch(appointment ->
                appointment.getCustomer() == null
                        || !customerId.equals(appointment.getCustomer().getId()))) {
            throw new NotFoundException("Cliente ou agendamento não encontrado.");
        }

        LocalDateTime now = now();
        String rawToken = newRawToken();
        CustomerAccessRecoveryTokenEntity token = recoveryTokens.saveAndFlush(
                new CustomerAccessRecoveryTokenEntity(
                        barbershopId, customerId, adminId, hash(rawToken), now, now.plus(LINK_LIFETIME)));
        List<CustomerAccessRecoveryTokenAppointmentEntity> grants = selected.stream()
                .map(appointment -> new CustomerAccessRecoveryTokenAppointmentEntity(
                        token.getId(), appointment.getId(), customerId, appointment.getBarber().getId(),
                        barbershopId, now))
                .toList();
        recoveryAppointments.saveAll(grants);

        return new CustomerAccessRecoveryLinkResponse("/?recoveryToken=" + rawToken, token.getExpiresAt());
    }

    public IssuedCustomerAccessSession redeem(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new CustomerAccessDeniedException();
        }
        LocalDateTime now = now();
        CustomerAccessRecoveryTokenEntity token = recoveryTokens.findByTokenHashForUpdate(hash(rawToken))
                .filter(value -> value.getRedeemedAt() == null && value.getExpiresAt().isAfter(now))
                .orElseThrow(CustomerAccessDeniedException::new);
        List<CustomerAccessRecoveryTokenAppointmentEntity> grants =
                recoveryAppointments.findAllByRecoveryTokenId(token.getId());
        if (grants.isEmpty()) {
            throw new CustomerAccessDeniedException();
        }

        List<UUID> ids = grants.stream()
                .map(CustomerAccessRecoveryTokenAppointmentEntity::getAppointmentId).toList();
        Map<UUID, AppointmentEntity> appointmentsById = appointments.findAllById(ids).stream()
                .collect(Collectors.toMap(AppointmentEntity::getId, Function.identity()));
        if (appointmentsById.size() != grants.size()) {
            throw new CustomerAccessDeniedException();
        }
        List<AppointmentEntity> selected = new ArrayList<>(grants.size());
        for (CustomerAccessRecoveryTokenAppointmentEntity grant : grants) {
            AppointmentEntity appointment = appointmentsById.get(grant.getAppointmentId());
            if (appointment == null
                    || !token.getCustomerId().equals(appointment.getCustomer().getId())
                    || !token.getBarbershopId().equals(appointment.getBarber().getBarbershop().getId())
                    || !grant.getBarberId().equals(appointment.getBarber().getId())
                    || !grant.getCustomerId().equals(token.getCustomerId())
                    || !grant.getBarbershopId().equals(token.getBarbershopId())) {
                throw new CustomerAccessDeniedException();
            }
            selected.add(appointment);
        }

        CustomerEntity customer = customers.findByIdAndBarbershopId(
                        token.getCustomerId(), token.getBarbershopId())
                .orElseThrow(CustomerAccessDeniedException::new);
        IssuedCustomerAccessSession issued = sessions.issueForAppointments(
                token.getBarbershopId(), customer, selected);
        token.setRedeemedAt(now);
        recoveryTokens.save(token);
        return issued;
    }

    private LocalDateTime now() {
        return ZonedDateTime.now(clock.withZone(BUSINESS_ZONE)).toLocalDateTime();
    }

    private String newRawToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String rawToken) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }
}
