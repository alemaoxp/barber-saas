package com.barbersaas.customeraccess;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.barbers.entity.BarberEntity;
import com.barbersaas.barbers.repository.BarberRepository;
import com.barbersaas.barbershops.entity.BarbershopEntity;
import com.barbersaas.customeraccess.dto.CustomerAccessRecoveryLinkResponse;
import com.barbersaas.customeraccess.entity.CustomerAccessRecoveryTokenAppointmentEntity;
import com.barbersaas.customeraccess.entity.CustomerAccessRecoveryTokenEntity;
import com.barbersaas.customeraccess.repository.CustomerAccessRecoveryTokenAppointmentRepository;
import com.barbersaas.customeraccess.repository.CustomerAccessRecoveryTokenRepository;
import com.barbersaas.customeraccess.service.CustomerAccessDeniedException;
import com.barbersaas.customeraccess.service.CustomerAccessRecoveryService;
import com.barbersaas.customeraccess.service.CustomerAccessSessionService;
import com.barbersaas.customeraccess.service.IssuedCustomerAccessSession;
import com.barbersaas.customers.entity.CustomerEntity;
import com.barbersaas.customers.repository.CustomerRepository;
import com.barbersaas.services.entity.ServiceEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerAccessRecoveryServiceTest {
    private static final UUID SHOP_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID BARBER_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID CUSTOMER_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_CUSTOMER_ID = UUID.fromString("30000000-0000-0000-0000-000000000002");
    private static final UUID APPOINTMENT_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID TOKEN_ID = UUID.fromString("50000000-0000-0000-0000-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("60000000-0000-0000-0000-000000000001");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 18, 9, 0);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-18T12:00:00Z"), ZoneOffset.UTC);

    @Mock private CustomerRepository customers;
    @Mock private BarberRepository barbers;
    @Mock private AppointmentRepository appointments;
    @Mock private CustomerAccessRecoveryTokenRepository recoveryTokens;
    @Mock private CustomerAccessRecoveryTokenAppointmentRepository recoveryAppointments;
    @Mock private CustomerAccessSessionService sessions;

    private CustomerAccessRecoveryService service;
    private CustomerEntity customer;
    private AppointmentEntity appointment;

    @BeforeEach
    void setUp() {
        service = new CustomerAccessRecoveryService(
                customers, barbers, appointments, recoveryTokens, recoveryAppointments, sessions, CLOCK);
        BarbershopEntity shop = new BarbershopEntity(SHOP_ID, "Teste", true);
        customer = customer(CUSTOMER_ID, shop);
        BarberEntity barber = new BarberEntity("Barbeiro", "barbeiro@example.test", "(11) 99999-9999", "Corte", true);
        barber.setId(BARBER_ID);
        barber.setBarbershop(shop);
        ServiceEntity haircut = new ServiceEntity("Corte", "", 30, BigDecimal.TEN, true);
        appointment = new AppointmentEntity(customer, barber, List.of(haircut), BigDecimal.TEN,
                NOW.plusDays(1), AppointmentStatus.SCHEDULED, null);
        ReflectionTestUtils.setField(appointment, "id", APPOINTMENT_ID);
    }

    @Test
    void issuesHashedSingleUseLinkForOnlyTheSelectedAppointment() {
        when(barbers.findByIdAndBarbershopId(BARBER_ID, SHOP_ID)).thenReturn(Optional.of(appointment.getBarber()));
        when(customers.findByIdAndBarbershopId(CUSTOMER_ID, SHOP_ID)).thenReturn(Optional.of(customer));
        when(appointments.findAllByIdInAndBarberIdOrderByAppointmentDateTimeAsc(Set.of(APPOINTMENT_ID), BARBER_ID))
                .thenReturn(List.of(appointment));
        when(recoveryTokens.saveAndFlush(any())).thenAnswer(invocation -> {
            CustomerAccessRecoveryTokenEntity value = invocation.getArgument(0);
            ReflectionTestUtils.setField(value, "id", TOKEN_ID);
            return value;
        });

        CustomerAccessRecoveryLinkResponse result = service.issueLink(
                BARBER_ID, SHOP_ID, ADMIN_ID, CUSTOMER_ID, List.of(APPOINTMENT_ID));

        String rawToken = result.link().substring(result.link().indexOf("recoveryToken=") + "recoveryToken=".length());
        ArgumentCaptor<CustomerAccessRecoveryTokenEntity> tokenCaptor =
                ArgumentCaptor.forClass(CustomerAccessRecoveryTokenEntity.class);
        verify(recoveryTokens).saveAndFlush(tokenCaptor.capture());
        assertTrue(result.link().startsWith("/?recoveryToken="));
        assertEquals(NOW.plusMinutes(15), result.expiresAt());
        assertEquals(ADMIN_ID, tokenCaptor.getValue().getIssuedByAdminId());
        assertEquals(CUSTOMER_ID, tokenCaptor.getValue().getCustomerId());
        assertNotEquals(rawToken, tokenCaptor.getValue().getTokenHash());
        assertEquals(64, tokenCaptor.getValue().getTokenHash().length());
        verify(recoveryAppointments).saveAll(any());
    }

    @Test
    void refusesAppointmentOwnedByAnotherCustomerWithoutCreatingLink() {
        when(barbers.findByIdAndBarbershopId(BARBER_ID, SHOP_ID)).thenReturn(Optional.of(appointment.getBarber()));
        when(customers.findByIdAndBarbershopId(CUSTOMER_ID, SHOP_ID)).thenReturn(Optional.of(customer));
        appointment.setCustomer(customer(OTHER_CUSTOMER_ID, appointment.getBarber().getBarbershop()));
        when(appointments.findAllByIdInAndBarberIdOrderByAppointmentDateTimeAsc(Set.of(APPOINTMENT_ID), BARBER_ID))
                .thenReturn(List.of(appointment));

        assertThrows(com.barbersaas.exception.NotFoundException.class,
                () -> service.issueLink(BARBER_ID, SHOP_ID, ADMIN_ID, CUSTOMER_ID, List.of(APPOINTMENT_ID)));
        verify(recoveryTokens, never()).saveAndFlush(any());
    }

    @Test
    void redemptionGrantsOnlySelectedAppointmentsAndCannotBeReplayed() {
        String rawToken = "one-time-recovery-token";
        CustomerAccessRecoveryTokenEntity token = new CustomerAccessRecoveryTokenEntity(
                SHOP_ID, CUSTOMER_ID, ADMIN_ID, "unused-hash", NOW.minusMinutes(1), NOW.plusMinutes(14));
        ReflectionTestUtils.setField(token, "id", TOKEN_ID);
        CustomerAccessRecoveryTokenAppointmentEntity grant = new CustomerAccessRecoveryTokenAppointmentEntity(
                TOKEN_ID, APPOINTMENT_ID, CUSTOMER_ID, BARBER_ID, SHOP_ID, NOW);
        when(recoveryTokens.findByTokenHashForUpdate(anyString())).thenReturn(Optional.of(token));
        when(recoveryAppointments.findAllByRecoveryTokenId(TOKEN_ID)).thenReturn(List.of(grant));
        when(appointments.findAllById(List.of(APPOINTMENT_ID))).thenReturn(List.of(appointment));
        when(customers.findByIdAndBarbershopId(CUSTOMER_ID, SHOP_ID)).thenReturn(Optional.of(customer));
        IssuedCustomerAccessSession issued = new IssuedCustomerAccessSession(
                UUID.randomUUID(), CUSTOMER_ID, SHOP_ID, "session-cookie-secret");
        when(sessions.issueForAppointments(SHOP_ID, customer, List.of(appointment))).thenReturn(issued);

        assertEquals(issued, service.redeem(rawToken));
        assertEquals(NOW, token.getRedeemedAt());
        verify(recoveryTokens).save(token);
        verify(sessions).issueForAppointments(SHOP_ID, customer, List.of(appointment));
        assertThrows(CustomerAccessDeniedException.class, () -> service.redeem(rawToken));
        verify(sessions, org.mockito.Mockito.times(1))
                .issueForAppointments(eq(SHOP_ID), eq(customer), eq(List.of(appointment)));
    }

    @Test
    void rejectsExpiredRecoveryTokenBeforeCreatingASession() {
        CustomerAccessRecoveryTokenEntity expired = new CustomerAccessRecoveryTokenEntity(
                SHOP_ID, CUSTOMER_ID, ADMIN_ID, "expired-hash", NOW.minusHours(2), NOW.minusHours(1));
        when(recoveryTokens.findByTokenHashForUpdate(anyString())).thenReturn(Optional.of(expired));

        assertThrows(CustomerAccessDeniedException.class, () -> service.redeem("expired"));
        verify(sessions, never()).issueForAppointments(any(), any(), any());
    }

    private static CustomerEntity customer(UUID id, BarbershopEntity shop) {
        CustomerEntity value = new CustomerEntity("Cliente", "11900000000", null, null, null, true);
        ReflectionTestUtils.setField(value, "id", id);
        value.setBarbershop(shop);
        return value;
    }
}
