package com.barbersaas.auth;

import com.barbersaas.auth.AdminLoginRateLimitExceededException;
import com.barbersaas.auth.AdminLoginRateLimitFilter;
import com.barbersaas.auth.AdminLoginRateLimitStorageException;
import com.barbersaas.auth.AdminLoginRateLimiter;

import com.barbersaas.appointments.service.AppointmentService;
import com.barbersaas.appointments.service.PublicAppointmentService;
import com.barbersaas.appointments.dto.CreatePublicAppointmentRequest;
import com.barbersaas.appointments.dto.PublicAppointmentResponse;
import com.barbersaas.appointments.service.PublicAppointmentCreationResult;
import com.barbersaas.availabilityinterest.service.AvailabilityInterestService;
import com.barbersaas.availabilityinterest.dto.AvailabilityInterestResponse;
import com.barbersaas.availabilityinterest.enums.AvailabilityInterestStatus;
import com.barbersaas.availabilityinterest.dto.AcceptAvailabilityInterestRequest;
import com.barbersaas.availabilityinterest.dto.CreateAvailabilityInterestRequest;
import com.barbersaas.barbers.controller.BarberController;
import com.barbersaas.barbers.dto.BarberResponse;
import com.barbersaas.barbers.entity.BarberEntity;
import com.barbersaas.barbers.repository.BarberRepository;
import com.barbersaas.barbers.service.BarberService;
import com.barbersaas.auth.dto.AdminLoginResponse;
import com.barbersaas.auth.dto.AdminUserResponse;
import com.barbersaas.auth.entity.AdminSessionEntity;
import com.barbersaas.auth.entity.AdminUserEntity;
import com.barbersaas.controller.HelloController;
import com.barbersaas.customeraccess.controller.CustomerAccessController;
import com.barbersaas.customeraccess.controller.CustomerAccessRecoveryController;
import com.barbersaas.customeraccess.entity.CustomerAccessSessionEntity;
import com.barbersaas.customeraccess.service.CustomerAccessCookie;
import com.barbersaas.customeraccess.service.CustomerAccessDeniedException;
import com.barbersaas.customeraccess.service.CustomerAccessRecoveryService;
import com.barbersaas.customeraccess.service.CustomerAccessSessionService;
import com.barbersaas.customeraccess.service.IssuedCustomerAccessSession;
import com.barbersaas.customeraccess.dto.RedeemCustomerAccessRecoveryRequest;
import com.barbersaas.exception.GlobalExceptionHandler;
import com.barbersaas.fixedappointments.controller.FixedAppointmentSeriesController;
import com.barbersaas.fixedappointments.service.FixedAppointmentSeriesService;
import com.barbersaas.push.controller.PublicPushController;
import com.barbersaas.push.controller.PushTestController;
import com.barbersaas.push.service.PushTestService;
import com.barbersaas.push.service.WebPushService;
import com.barbersaas.services.controller.PublicServiceController;
import com.barbersaas.services.service.ServiceService;
import com.barbersaas.appointments.controller.PublicAppointmentController;
import com.barbersaas.appointments.controller.PublicAppointmentRateLimitFilter;
import com.barbersaas.appointments.controller.PublicAvailabilityController;
import com.barbersaas.appointments.service.PublicAppointmentRateLimiter;
import com.barbersaas.availabilityinterest.controller.AvailabilityInterestController;
import com.barbersaas.barbershops.entity.BarbershopEntity;
import com.barbersaas.config.CustomerAccessOriginFilter;
import com.barbersaas.config.ClientIpProperties;
import com.barbersaas.config.ClientIpResolver;
import com.barbersaas.config.SecurityConfig;
import com.barbersaas.config.WebConfig;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        BarberController.class,
        AdminAuthController.class,
        FixedAppointmentSeriesController.class,
        HelloController.class,
        PublicServiceController.class,
        PublicAvailabilityController.class,
        PublicAppointmentController.class,
        AvailabilityInterestController.class,
        PublicPushController.class,
        CustomerAccessController.class,
        CustomerAccessRecoveryController.class,
        PushTestController.class
}, properties = {"app.cors.allowed-origin-patterns=http://localhost:*",
        "app.client-ip.trusted-proxies=10.0.0.0/8"})
@ActiveProfiles("local")
@Import({SecurityConfig.class, AdminAuthenticationFilter.class, BarbershopAccessFilter.class,
        AdminLoginRateLimitFilter.class, PublicAppointmentRateLimitFilter.class, CustomerAccessOriginFilter.class,
        ClientIpProperties.class, ClientIpResolver.class,
        GlobalExceptionHandler.class, WebConfig.class})
class SecurityPolicyIntegrationTest {
    private static final UUID ADMIN_SHOP_ID = UUID.randomUUID();
    private static final UUID FOREIGN_SHOP_ID = UUID.randomUUID();
    private static final UUID BARBER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID APPOINTMENT_ID = UUID.randomUUID();
    private static final UUID SERVICE_ID = UUID.randomUUID();
    private static final String CONTEXT_PATH = "/tenant-prefix";
    private static final String CLIENT_COOKIE = "customer-session-token";

    @Autowired
    private MockMvc http;

    @MockBean private AdminAuthService adminAuth;
    @MockBean private AdminLoginRateLimiter loginRateLimiter;
    @MockBean private PublicAppointmentRateLimiter publicAppointmentRateLimiter;
    @MockBean private BarberRepository barbers;
    @MockBean private BarberService barberService;
    @MockBean private FixedAppointmentSeriesService fixedSeries;
    @MockBean private AppointmentService appointments;
    @MockBean private ServiceService services;
    @MockBean private PublicAppointmentService publicAppointments;
    @MockBean private AvailabilityInterestService interests;
    @MockBean private WebPushService webPush;
    @MockBean private CustomerAccessSessionService customerSessions;
    @MockBean private CustomerAccessRecoveryService recovery;
    @MockBean private CustomerAccessCookie customerCookie;
    @MockBean private PushTestService pushTest;

    @BeforeEach
    void setUp() {
        when(adminAuth.authenticate("valid-admin-token"))
                .thenReturn(Optional.of(adminPrincipal(ADMIN_SHOP_ID)));
        when(adminAuth.authenticate("invalid-admin-token")).thenReturn(Optional.empty());
        when(adminAuth.login("admin@example.test", "test-password", "127.0.0.1"))
                .thenReturn(new AdminLoginResponse("issued-test-token",
                        new AdminUserResponse(UUID.randomUUID(), "Test Admin", "admin@example.test",
                                ADMIN_SHOP_ID, "Test Shop")));
        when(barbers.findById(BARBER_ID)).thenReturn(Optional.of(barber(BARBER_ID, ADMIN_SHOP_ID)));
        when(barberService.findById(ADMIN_SHOP_ID, BARBER_ID))
                .thenReturn(new BarberResponse(BARBER_ID, "Test Barber", "test@example.test",
                        "11900000000", null, true));
        when(fixedSeries.list(ADMIN_SHOP_ID)).thenReturn(List.of());
        when(services.findActive(BARBER_ID)).thenReturn(List.of());
        when(appointments.getAvailableSlots(eq(BARBER_ID), any(LocalDate.class))).thenReturn(List.of());
        when(webPush.publicKey()).thenReturn("test-public-key");
        when(customerCookie.clear()).thenReturn("barber_customer_access=; Max-Age=0");
        when(customerCookie.issue(any())).thenReturn("barber_customer_access=test-session");
    }

    @Test
    void adminRoutesRequireValidAdminAndRetainRoleAccess() throws Exception {
        http.perform(get("/api/v1/barbers/{id}", BARBER_ID))
                .andExpect(status().isUnauthorized());
        http.perform(get("/api/v1/barbers/{id}", BARBER_ID)
                        .header("Authorization", "Bearer invalid-admin-token"))
                .andExpect(status().isUnauthorized());
        http.perform(get("/api/v1/barbers/{id}", BARBER_ID)
                        .header("Authorization", "Bearer valid-admin-token"))
                .andExpect(status().isOk());

        http.perform(get("/api/admin/fixed-appointments"))
                .andExpect(status().isUnauthorized());
        http.perform(get("/api/admin/fixed-appointments")
                        .header("Authorization", "Bearer valid-admin-token"))
                .andExpect(status().isOk());

        when(adminAuth.toUserResponse(any(AdminUserEntity.class)))
                .thenReturn(new AdminUserResponse(UUID.randomUUID(), "Test Admin", "admin@example.test",
                        ADMIN_SHOP_ID, "Test Shop"));
        http.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        http.perform(get("/api/auth/me").header("Authorization", "Bearer valid-admin-token"))
                .andExpect(status().isOk());
        http.perform(post("/api/auth/logout")).andExpect(status().isUnauthorized());
        http.perform(post("/api/auth/logout").header("Authorization", "Bearer valid-admin-token"))
                .andExpect(status().isOk());
    }

    @Test
    void developmentPushUtilityRequiresAdmin() throws Exception {
        when(pushTest.publicKey()).thenReturn("test-dev-public-key");
        String subscription = "{\"endpoint\":\"https://push.example.test/sub\","
                + "\"p256dh\":\"test-key\",\"auth\":\"test-auth\"}";
        http.perform(get("/api/dev/push/public-key")).andExpect(status().isUnauthorized());
        http.perform(get("/api/dev/push/public-key")
                        .header("Authorization", "Bearer valid-admin-token"))
                .andExpect(status().isOk());
        http.perform(post("/api/dev/push/subscription").contentType(MediaType.APPLICATION_JSON)
                        .content(subscription))
                .andExpect(status().isUnauthorized());
        http.perform(post("/api/dev/push/subscription").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer valid-admin-token").content(subscription))
                .andExpect(status().isNoContent());
        http.perform(post("/api/dev/push/send")).andExpect(status().isUnauthorized());
        http.perform(post("/api/dev/push/send")
                        .header("Authorization", "Bearer valid-admin-token"))
                .andExpect(status().isNoContent());
        verify(pushTest).sendTestNotification();
    }

    @Test
    void loginAndFlutterPublicReadsRemainAccessible() throws Exception {
        http.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@example.test\",\"password\":\"test-password\"}")
                        .with(request -> { request.setRemoteAddr("127.0.0.1"); return request; }))
                .andExpect(status().isOk());
        org.mockito.Mockito.verify(loginRateLimiter).consumeIpAttempt("127.0.0.1");
        http.perform(get("/hello")).andExpect(status().isOk());
        http.perform(get("/api/public/barbers/{id}/services", BARBER_ID))
                .andExpect(status().isOk());
        http.perform(get("/api/public/barbers/{id}/available-slots", BARBER_ID)
                        .param("date", "2026-12-10"))
                .andExpect(status().isOk());
        http.perform(get("/api/public/push/public-key")).andExpect(status().isOk());
    }

    @Test
    void loginAndPublicBookingUseTheValidatedClientAddressFromTheSameProxyChain() throws Exception {
        when(adminAuth.login("admin@example.test", "test-password", "198.51.100.17"))
                .thenReturn(new AdminLoginResponse("issued-test-token",
                        new AdminUserResponse(UUID.randomUUID(), "Test Admin", "admin@example.test",
                                ADMIN_SHOP_ID, "Test Shop")));
        String forwardedChain = "203.0.113.99, 198.51.100.17, 10.0.0.2";

        http.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@example.test\",\"password\":\"test-password\"}")
                        .header("X-Forwarded-For", forwardedChain)
                        .with(request -> { request.setRemoteAddr("10.0.0.3"); return request; }))
                .andExpect(status().isOk());
        org.mockito.Mockito.verify(loginRateLimiter).consumeIpAttempt("198.51.100.17");
        org.mockito.Mockito.verify(adminAuth).login("admin@example.test", "test-password", "198.51.100.17");

        when(publicAppointments.createPublicAppointment(eq(BARBER_ID), any(CreatePublicAppointmentRequest.class),
                isNull())).thenReturn(new PublicAppointmentCreationResult(new PublicAppointmentResponse(),
                "new-client-session"));
        http.perform(post("/api/public/appointments").param("barberId", BARBER_ID.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerName\":\"Test Customer\",\"customerPhone\":\"11987654321\","
                                + "\"serviceIds\":[\"" + SERVICE_ID + "\"],"
                                + "\"appointmentDateTime\":\"2026-12-10T10:00:00\"}")
                        .header("X-Forwarded-For", forwardedChain)
                        .with(request -> { request.setRemoteAddr("10.0.0.3"); return request; }))
                .andExpect(status().isCreated());
        org.mockito.Mockito.verify(publicAppointmentRateLimiter).consumeAttempt("198.51.100.17");
    }

    @Test
    void malformedLoginIsCountedBeforeControllerValidation() throws Exception {
        http.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"\"}")
                        .with(request -> { request.setRemoteAddr("198.51.100.26"); return request; }))
                .andExpect(status().isBadRequest());
        org.mockito.Mockito.verify(loginRateLimiter).consumeIpAttempt("198.51.100.26");
        org.mockito.Mockito.verify(adminAuth, org.mockito.Mockito.never()).login(any(), any(), any());
    }

    @Test
    void loginRateLimitReturnsGeneric429AndRetryAfterBeforeAuthentication() throws Exception {
        doThrow(new AdminLoginRateLimitExceededException(73))
                .when(loginRateLimiter).consumeIpAttempt(org.mockito.ArgumentMatchers.anyString());

        http.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@example.test\",\"password\":\"wrong\"}")
                        .header("Origin", "http://localhost:63827")
                        .with(request -> { request.setRemoteAddr("198.51.100.23"); return request; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "73"))
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:63827"))
                .andExpect(header().string("Access-Control-Expose-Headers", "Retry-After"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                        "$.error").value("Muitas tentativas. Aguarde antes de tentar novamente."));
        org.mockito.Mockito.verify(adminAuth, org.mockito.Mockito.never()).login(any(), any(), any());
    }

    @Test
    void loginRateLimitStorageFailureReturns503InsteadOfAuthenticationFailure() throws Exception {
        doThrow(new AdminLoginRateLimitStorageException(new IllegalStateException("isolated test failure")))
                .when(loginRateLimiter).consumeIpAttempt("198.51.100.24");

        http.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@example.test\",\"password\":\"wrong\"}")
                        .with(request -> { request.setRemoteAddr("198.51.100.24"); return request; }))
                .andExpect(status().isServiceUnavailable())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                        "$.error").value("O serviço de autenticação está temporariamente indisponível."));
        org.mockito.Mockito.verify(adminAuth, org.mockito.Mockito.never()).login(any(), any(), any());
    }

    @Test
    void pairCooldownAlsoReturns429FromTheAuthenticationService() throws Exception {
        when(adminAuth.login("admin@example.test", "wrong", "198.51.100.25"))
                .thenThrow(new AdminLoginRateLimitExceededException(30));

        http.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@example.test\",\"password\":\"wrong\"}")
                        .with(request -> { request.setRemoteAddr("198.51.100.25"); return request; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"));
    }

    @Test
    void newBookingAndCustomerLogoutRemainAvailableWithoutSpringAdminAuth() throws Exception {
        when(publicAppointments.createPublicAppointment(eq(BARBER_ID), any(CreatePublicAppointmentRequest.class),
                isNull())).thenReturn(new PublicAppointmentCreationResult(new PublicAppointmentResponse(),
                "new-client-session"));
        http.perform(post("/api/public/appointments").param("barberId", BARBER_ID.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerName\":\"Test Customer\",\"customerPhone\":\"11987654321\","
                                + "\"serviceIds\":[\"" + UUID.randomUUID() + "\"],"
                                + "\"appointmentDateTime\":\"2026-12-10T10:00:00\"}")
                        .header("X-Forwarded-For", "203.0.113.99")
                        .header("X-Real-IP", "203.0.113.99")
                        .header("Forwarded", "for=203.0.113.99")
                        .with(request -> { request.setRemoteAddr("198.51.100.31"); return request; }))
                .andExpect(status().isCreated());
        org.mockito.Mockito.verify(publicAppointmentRateLimiter).consumeAttempt("198.51.100.31");
        http.perform(post("/api/public/customer-access/logout"))
                .andExpect(status().isNoContent());
        org.mockito.Mockito.verify(loginRateLimiter, org.mockito.Mockito.never())
                .consumeIpAttempt(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void publicAppointmentRateLimitReturns429BeforeCreatingBooking() throws Exception {
        doThrow(new AdminLoginRateLimitExceededException(487))
                .when(publicAppointmentRateLimiter).consumeAttempt("198.51.100.32");

        http.perform(post("/api/public/appointments").param("barberId", BARBER_ID.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerName\":\"Test Customer\",\"customerPhone\":\"11987654321\","
                                + "\"serviceIds\":[\"" + SERVICE_ID + "\"],"
                                + "\"appointmentDateTime\":\"2026-12-10T10:00:00\"}")
                        .header("Origin", "http://localhost:63827")
                        .with(request -> { request.setRemoteAddr("198.51.100.32"); return request; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "487"))
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:63827"))
                .andExpect(header().string("Access-Control-Expose-Headers", "Retry-After"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                        "$.error").value("Muitas tentativas. Aguarde antes de tentar novamente."));
        org.mockito.Mockito.verify(publicAppointments, org.mockito.Mockito.never())
                .createPublicAppointment(any(), any(), any());
    }

    @Test
    void publicAppointmentRateLimitStorageFailureReturns503BeforeCreatingBooking() throws Exception {
        doThrow(new AdminLoginRateLimitStorageException(new IllegalStateException("isolated test failure")))
                .when(publicAppointmentRateLimiter).consumeAttempt("198.51.100.33");

        http.perform(post("/api/public/appointments").param("barberId", BARBER_ID.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerName\":\"Test Customer\",\"customerPhone\":\"11987654321\","
                                + "\"serviceIds\":[\"" + SERVICE_ID + "\"],"
                                + "\"appointmentDateTime\":\"2026-12-10T10:00:00\"}")
                        .with(request -> { request.setRemoteAddr("198.51.100.33"); return request; }))
                .andExpect(status().isServiceUnavailable())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                        "$.error").value("Serviço temporariamente indisponível."));
        org.mockito.Mockito.verify(publicAppointments, org.mockito.Mockito.never())
                .createPublicAppointment(any(), any(), any());
    }

    @Test
    void customerAppointmentAndInterestRoutesReachSessionAuthorization() throws Exception {
        when(publicAppointments.findPublicAppointments(BARBER_ID, null))
                .thenThrow(new CustomerAccessDeniedException());
        when(publicAppointments.findPublicAppointments(BARBER_ID, CLIENT_COOKIE)).thenReturn(List.of());
        doThrow(new CustomerAccessDeniedException()).when(publicAppointments)
                .cancelPublicAppointment(BARBER_ID, APPOINTMENT_ID, null);
        doThrow(new CustomerAccessDeniedException()).when(publicAppointments)
                .setReminderConsent(BARBER_ID, APPOINTMENT_ID, null, true);

        http.perform(get("/api/public/appointments").param("barberId", BARBER_ID.toString()))
                .andExpect(status().isUnauthorized());
        verify(publicAppointments).findPublicAppointments(BARBER_ID, null);
        http.perform(get("/api/public/appointments").param("barberId", BARBER_ID.toString())
                        .cookie(new Cookie(CustomerAccessCookie.NAME, CLIENT_COOKIE)))
                .andExpect(status().isOk());
        http.perform(delete("/api/public/appointments/{appointmentId}", APPOINTMENT_ID)
                        .param("barberId", BARBER_ID.toString()))
                .andExpect(status().isUnauthorized());
        http.perform(delete("/api/public/appointments/{appointmentId}", APPOINTMENT_ID)
                        .param("barberId", BARBER_ID.toString())
                        .cookie(new Cookie(CustomerAccessCookie.NAME, CLIENT_COOKIE))
                        .header("Origin", "http://localhost:63827"))
                .andExpect(status().isNoContent());
        http.perform(put("/api/public/appointments/{appointmentId}/reminder-consent", APPOINTMENT_ID)
                        .param("barberId", BARBER_ID.toString()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isUnauthorized());
        http.perform(put("/api/public/appointments/{appointmentId}/reminder-consent", APPOINTMENT_ID)
                        .param("barberId", BARBER_ID.toString()).contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie(CustomerAccessCookie.NAME, CLIENT_COOKIE))
                        .header("Origin", "http://localhost:63827").content("{\"enabled\":true}"))
                .andExpect(status().isNoContent());

        when(interests.findActiveForSession(null, CUSTOMER_ID, APPOINTMENT_ID))
                .thenThrow(new CustomerAccessDeniedException());
        when(interests.findActiveForSession(CLIENT_COOKIE, CUSTOMER_ID, APPOINTMENT_ID))
                .thenReturn(Optional.empty());
        http.perform(get("/api/v1/customers/{customerId}/availability-interests/active", CUSTOMER_ID)
                        .param("appointmentId", APPOINTMENT_ID.toString()))
                .andExpect(status().isUnauthorized());
        http.perform(get("/api/v1/customers/{customerId}/availability-interests/active", CUSTOMER_ID)
                        .param("appointmentId", APPOINTMENT_ID.toString())
                        .cookie(new Cookie(CustomerAccessCookie.NAME, CLIENT_COOKIE)))
                .andExpect(status().isNoContent());
    }

    @Test
    void allInterestRouteMethodsReachTheClientSessionService() throws Exception {
        AvailabilityInterestResponse response = new AvailabilityInterestResponse(
                UUID.randomUUID(), CUSTOMER_ID, APPOINTMENT_ID, LocalDateTime.now(),
                AvailabilityInterestStatus.ACTIVE);
        when(interests.createForSession(isNull(), eq(CUSTOMER_ID), any(CreateAvailabilityInterestRequest.class)))
                .thenThrow(new CustomerAccessDeniedException());
        when(interests.createForSession(eq(CLIENT_COOKIE), eq(CUSTOMER_ID), any(CreateAvailabilityInterestRequest.class)))
                .thenReturn(response);
        when(interests.findByIdForSession(isNull(), eq(CUSTOMER_ID), eq(APPOINTMENT_ID)))
                .thenThrow(new CustomerAccessDeniedException());
        when(interests.findByIdForSession(CLIENT_COOKIE, CUSTOMER_ID, APPOINTMENT_ID)).thenReturn(response);
        doThrow(new CustomerAccessDeniedException()).when(interests)
                .cancelForSession(isNull(), eq(CUSTOMER_ID), eq(APPOINTMENT_ID));
        doThrow(new CustomerAccessDeniedException()).when(interests)
                .acceptForSession(isNull(), eq(CUSTOMER_ID), eq(APPOINTMENT_ID), any(AcceptAvailabilityInterestRequest.class));
        when(interests.acceptForSession(eq(CLIENT_COOKIE), eq(CUSTOMER_ID), eq(APPOINTMENT_ID),
                any(AcceptAvailabilityInterestRequest.class))).thenReturn(response);
        doThrow(new CustomerAccessDeniedException()).when(interests)
                .findOpportunitiesForSession(isNull(), eq(CUSTOMER_ID), eq(APPOINTMENT_ID));
        when(interests.findOpportunitiesForSession(CLIENT_COOKIE, CUSTOMER_ID, APPOINTMENT_ID)).thenReturn(List.of());

        Cookie clientCookie = new Cookie(CustomerAccessCookie.NAME, CLIENT_COOKIE);
        String origin = "http://localhost:63827";
        String base = "/api/v1/customers/" + CUSTOMER_ID + "/availability-interests";
        String createBody = "{\"appointmentId\":\"" + APPOINTMENT_ID + "\"}";
        String acceptBody = "{\"availableSlotId\":\"" + UUID.randomUUID() + "\"}";

        http.perform(post(base).contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isUnauthorized());
        http.perform(post(base).cookie(clientCookie).header("Origin", origin)
                        .contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated());
        http.perform(get(base + "/" + APPOINTMENT_ID)).andExpect(status().isUnauthorized());
        http.perform(get(base + "/" + APPOINTMENT_ID).cookie(clientCookie)).andExpect(status().isOk());
        http.perform(delete(base + "/" + APPOINTMENT_ID)).andExpect(status().isUnauthorized());
        http.perform(delete(base + "/" + APPOINTMENT_ID).cookie(clientCookie).header("Origin", origin))
                .andExpect(status().isNoContent());
        http.perform(post(base + "/" + APPOINTMENT_ID + "/accept")
                        .contentType(MediaType.APPLICATION_JSON).content(acceptBody))
                .andExpect(status().isUnauthorized());
        http.perform(post(base + "/" + APPOINTMENT_ID + "/accept").cookie(clientCookie)
                        .header("Origin", origin).contentType(MediaType.APPLICATION_JSON).content(acceptBody))
                .andExpect(status().isOk());
        http.perform(get(base + "/" + APPOINTMENT_ID + "/opportunities"))
                .andExpect(status().isUnauthorized());
        http.perform(get(base + "/" + APPOINTMENT_ID + "/opportunities").cookie(clientCookie))
                .andExpect(status().isOk());
    }

    @Test
    void pushSubscriptionAndRecoveryRemainPublicToSpringButSessionOrTokenValidated() throws Exception {
        var session = mock(CustomerAccessSessionEntity.class);
        when(session.getId()).thenReturn(UUID.randomUUID());
        when(session.getCustomerId()).thenReturn(CUSTOMER_ID);
        doThrow(new CustomerAccessDeniedException()).when(customerSessions).requireActiveAnywhere(null);
        when(customerSessions.requireActiveAnywhere(CLIENT_COOKIE)).thenReturn(session);

        String subscription = "{\"endpoint\":\"https://push.example.test/sub\","
                + "\"p256dh\":\"test-key\",\"auth\":\"test-auth\"}";
        http.perform(post("/api/public/push/subscriptions").contentType(MediaType.APPLICATION_JSON)
                        .content(subscription))
                .andExpect(status().isUnauthorized());
        http.perform(post("/api/public/push/subscriptions").contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie(CustomerAccessCookie.NAME, CLIENT_COOKIE))
                        .header("Origin", "http://localhost:63827").content(subscription))
                .andExpect(status().isNoContent());

        when(recovery.redeem("single-use-test-token"))
                .thenReturn(new IssuedCustomerAccessSession(UUID.randomUUID(), CUSTOMER_ID,
                        ADMIN_SHOP_ID, "issued-test-session"));
        http.perform(post("/api/public/customer-access/recovery/redeem")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"single-use-test-token\"}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void unknownPathsAndUnsupportedMethodsAreDeniedEvenForAdmin() throws Exception {
        http.perform(get("/api/not-a-real-route")).andExpect(status().isUnauthorized());
        http.perform(get("/api/not-a-real-route")
                        .header("Authorization", "Bearer valid-admin-token"))
                .andExpect(status().isForbidden());
        http.perform(get("/api/public/not-a-real-route")
                        .header("Authorization", "Bearer valid-admin-token"))
                .andExpect(status().isForbidden());
        http.perform(post("/api/public/barbers/{id}/services", BARBER_ID)
                        .header("Authorization", "Bearer valid-admin-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void publicRouteMatchersIgnoreContextPrefixAndCorsPreflightIsAllowed() throws Exception {
        http.perform(get(CONTEXT_PATH + "/api/public/barbers/{id}/services", BARBER_ID)
                        .contextPath(CONTEXT_PATH)
                        .servletPath("/api/public/barbers/" + BARBER_ID + "/services"))
                .andExpect(status().isOk());

        MockHttpServletRequestBuilder preflight = options("/api/v1/barbers/" + BARBER_ID)
                .servletPath("/api/v1/barbers/" + BARBER_ID)
                .header("Origin", "http://localhost:63827")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "Authorization");
        http.perform(preflight)
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:63827"));
    }

    @Test
    void errorDispatchIsNotBlockedByDenyByDefault() throws Exception {
        http.perform(request(HttpMethod.GET, "/api/unknown-error-target")
                        .with(mockRequest -> {
                            mockRequest.setDispatcherType(DispatcherType.ERROR);
                            return mockRequest;
                        }))
                .andExpect(status().isNotFound());
    }

    private AdminPrincipal adminPrincipal(UUID shopId) {
        BarbershopEntity shop = new BarbershopEntity(shopId, "Test Shop", true);
        AdminUserEntity user = new AdminUserEntity(shop, "Test Admin", "admin@example.test", "hash", true);
        AdminSessionEntity session = new AdminSessionEntity(user, "token-hash", LocalDateTime.now().plusDays(1));
        return new AdminPrincipal(user, session);
    }

    private BarberEntity barber(UUID barberId, UUID shopId) {
        BarberEntity barber = new BarberEntity("Test Barber", "barber@example.test", "11900000000", null, true);
        barber.setId(barberId);
        barber.setBarbershop(new BarbershopEntity(shopId, "Test Shop", true));
        return barber;
    }
}
