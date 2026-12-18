package com.barbersaas.customeraccess;

import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.enums.AppointmentStatus;
import com.barbersaas.barbers.entity.BarberEntity;
import com.barbersaas.barbershops.entity.BarbershopEntity;
import com.barbersaas.customeraccess.entity.CustomerAccessSessionAppointmentEntity;
import com.barbersaas.customeraccess.entity.CustomerAccessSessionEntity;
import com.barbersaas.customeraccess.repository.CustomerAccessSessionAppointmentRepository;
import com.barbersaas.customeraccess.repository.CustomerAccessSessionRepository;
import com.barbersaas.customeraccess.service.CustomerAccessSessionService;
import com.barbersaas.customers.entity.CustomerEntity;
import com.barbersaas.services.entity.ServiceEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerAccessSessionReminderConsentTest {

    @Mock private CustomerAccessSessionRepository sessions;
    @Mock private CustomerAccessSessionAppointmentRepository grants;

    @Test
    void recoveredSessionGrantsDoNotOptIntoRemindersAutomatically() {
        UUID shopId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID barberId = UUID.randomUUID();
        UUID appointmentId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        BarbershopEntity shop = new BarbershopEntity(shopId, "Test shop", true);
        CustomerEntity customer = new CustomerEntity("Test customer", "11900000000", null, null, null, true);
        ReflectionTestUtils.setField(customer, "id", customerId);
        customer.setBarbershop(shop);
        BarberEntity barber = new BarberEntity("Test barber", "barber@example.test", "11900000001", null, true);
        barber.setId(barberId);
        barber.setBarbershop(shop);
        AppointmentEntity appointment = new AppointmentEntity(customer, barber,
                List.of(new ServiceEntity("Cut", "", 30, BigDecimal.TEN, true)), BigDecimal.TEN,
                now.plusDays(1), AppointmentStatus.SCHEDULED, null);
        ReflectionTestUtils.setField(appointment, "id", appointmentId);
        when(sessions.save(any(CustomerAccessSessionEntity.class))).thenAnswer(invocation -> {
            CustomerAccessSessionEntity session = invocation.getArgument(0);
            ReflectionTestUtils.setField(session, "id", sessionId);
            return session;
        });
        when(grants.save(any(CustomerAccessSessionAppointmentEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        new CustomerAccessSessionService(sessions, grants)
                .issueForAppointments(shopId, customer, List.of(appointment));

        ArgumentCaptor<CustomerAccessSessionAppointmentEntity> captor =
                ArgumentCaptor.forClass(CustomerAccessSessionAppointmentEntity.class);
        verify(grants).save(captor.capture());
        assertFalse(captor.getValue().isRemindersEnabled());
    }
}
