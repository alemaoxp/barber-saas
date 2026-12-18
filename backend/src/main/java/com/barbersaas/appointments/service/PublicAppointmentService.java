package com.barbersaas.appointments.service;

import com.barbersaas.appointments.dto.CreatePublicAppointmentRequest;
import com.barbersaas.appointments.dto.PublicAppointmentResponse;
import com.barbersaas.appointments.entity.AppointmentEntity;
import com.barbersaas.appointments.repository.AppointmentRepository;
import com.barbersaas.barbers.entity.BarberEntity;
import com.barbersaas.barbers.repository.BarberRepository;
import com.barbersaas.customeraccess.entity.CustomerAccessSessionEntity;
import com.barbersaas.customeraccess.service.CustomerAccessSessionService;
import com.barbersaas.customeraccess.service.IssuedCustomerAccessSession;
import com.barbersaas.customers.entity.CustomerEntity;
import com.barbersaas.customers.repository.CustomerRepository;
import com.barbersaas.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Transactional
public class PublicAppointmentService {

    private final AppointmentService appointmentService;
    private final CustomerRepository customerRepository;
    private final BarberRepository barberRepository;
    private final AppointmentRepository appointmentRepository;
    private final CustomerAccessSessionService customerAccessSessionService;

    public PublicAppointmentService(AppointmentService appointmentService,
                                    CustomerRepository customerRepository,
                                    BarberRepository barberRepository,
                                    AppointmentRepository appointmentRepository,
                                    CustomerAccessSessionService customerAccessSessionService) {
        this.appointmentService = appointmentService;
        this.customerRepository = customerRepository;
        this.barberRepository = barberRepository;
        this.appointmentRepository = appointmentRepository;
        this.customerAccessSessionService = customerAccessSessionService;
    }

    public PublicAppointmentCreationResult createPublicAppointment(UUID barberId,
                                                                    CreatePublicAppointmentRequest request,
                                                                    String existingSessionToken) {
        BarberEntity barber = findBarber(barberId);
        CustomerEntity customer = findOrCreateCustomer(barber, request.getCustomerName(), request.getCustomerPhone());
        UUID barbershopId = barber.getBarbershop().getId();
        customerAccessSessionService.validateCustomerForBooking(barbershopId, customer.getId(), existingSessionToken);

        PublicAppointmentResponse response = appointmentService.createPublic(
                barberId,
                convertToAppointmentRequest(request, customer.getId()));
        AppointmentEntity appointment = appointmentRepository.findById(response.getId())
                .orElseThrow(() -> new NotFoundException("Agendamento não encontrado."));
        IssuedCustomerAccessSession issued = customerAccessSessionService.issueForBooking(
                barbershopId, customer, appointment, existingSessionToken);
        return new PublicAppointmentCreationResult(response, issued.rawToken());
    }

    public List<PublicAppointmentResponse> findPublicAppointments(UUID barberId, String sessionToken) {
        BarberEntity barber = findBarber(barberId);
        CustomerAccessSessionEntity session = customerAccessSessionService.requireActive(
                sessionToken, barber.getBarbershop().getId());
        List<PublicAppointmentResponse> responses = appointmentService.findPublicByIds(
                customerAccessSessionService.appointmentIds(session.getId()), barberId);
        Map<UUID, Boolean> reminderSettings = customerAccessSessionService.reminderSettings(session.getId());
        responses.forEach(response -> response.setRemindersEnabled(
                reminderSettings.getOrDefault(response.getId(), false)));
        return responses;
    }

    public void setReminderConsent(UUID barberId, UUID appointmentId, String sessionToken, boolean enabled) {
        BarberEntity barber = findBarber(barberId);
        CustomerAccessSessionEntity session = customerAccessSessionService.requireActive(
                sessionToken, barber.getBarbershop().getId());
        customerAccessSessionService.setAppointmentReminderConsent(session.getId(), appointmentId, enabled);
    }

    public void cancelPublicAppointment(UUID barberId, UUID appointmentId, String sessionToken) {
        BarberEntity barber = findBarber(barberId);
        CustomerAccessSessionEntity session = customerAccessSessionService.requireActive(
                sessionToken, barber.getBarbershop().getId());
        customerAccessSessionService.requireAppointmentAccess(session.getId(), appointmentId);
        appointmentService.cancelPublicById(barberId, appointmentId);
    }

    private BarberEntity findBarber(UUID barberId) {
        return barberRepository.findById(barberId)
                .orElseThrow(() -> new NotFoundException("Barbeiro não encontrado."));
    }

    private CustomerEntity findOrCreateCustomer(BarberEntity barber, String customerName, String customerPhone) {
        return customerRepository.findByBarbershopIdAndPhone(barber.getBarbershop().getId(), customerPhone)
                .orElseGet(() -> {
                    CustomerEntity newCustomer = new CustomerEntity();
                    newCustomer.setName(customerName);
                    newCustomer.setPhone(customerPhone);
                    newCustomer.setActive(true);
                    newCustomer.setBarbershop(barber.getBarbershop());
                    return customerRepository.save(newCustomer);
                });
    }

    private com.barbersaas.appointments.dto.CreateAppointmentRequest convertToAppointmentRequest(
            CreatePublicAppointmentRequest publicRequest, UUID customerId) {
        com.barbersaas.appointments.dto.CreateAppointmentRequest request =
                new com.barbersaas.appointments.dto.CreateAppointmentRequest();
        request.setCustomerId(customerId);
        request.setServiceIds(publicRequest.getServiceIds());
        request.setAppointmentDateTime(publicRequest.getAppointmentDateTime());
        request.setNotes(publicRequest.getNotes());
        return request;
    }
}
