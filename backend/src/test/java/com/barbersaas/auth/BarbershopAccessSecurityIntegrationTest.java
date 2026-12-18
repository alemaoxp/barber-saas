package com.barbersaas.auth;

import com.barbersaas.auth.entity.AdminSessionEntity;
import com.barbersaas.auth.entity.AdminUserEntity;
import com.barbersaas.barbers.controller.BarberController;
import com.barbersaas.barbers.dto.BarberResponse;
import com.barbersaas.barbers.entity.BarberEntity;
import com.barbersaas.barbers.repository.BarberRepository;
import com.barbersaas.barbers.service.BarberService;
import com.barbersaas.barbershops.entity.BarbershopEntity;
import com.barbersaas.config.CustomerAccessOriginFilter;
import com.barbersaas.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = BarberController.class,
        properties = "app.cors.allowed-origin-patterns=http://localhost")
@ActiveProfiles("local")
@Import({SecurityConfig.class, AdminAuthenticationFilter.class,
        BarbershopAccessFilter.class, CustomerAccessOriginFilter.class,
        AdminLoginRateLimitFilter.class, com.barbersaas.appointments.controller.PublicAppointmentRateLimitFilter.class})
class BarbershopAccessSecurityIntegrationTest {
    private static final UUID ADMIN_SHOP_ID = UUID.randomUUID();
    private static final UUID FOREIGN_SHOP_ID = UUID.randomUUID();
    private static final UUID BARBER_ID = UUID.randomUUID();
    private static final String CONTEXT_PATH = "/tenant-prefix";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AdminAuthService authService;

    @MockBean
    private BarberRepository barbers;

    @MockBean
    private BarberService barberService;

    @MockBean private AdminLoginRateLimiter loginRateLimiter;
    @MockBean private com.barbersaas.appointments.service.PublicAppointmentRateLimiter publicRateLimiter;
    @MockBean private com.barbersaas.config.ClientIpResolver clientIpResolver;

    @BeforeEach
    void setUp() {
        when(authService.authenticate("valid-test-token"))
                .thenReturn(Optional.of(adminPrincipal(ADMIN_SHOP_ID)));
        when(barberService.findById(ADMIN_SHOP_ID, BARBER_ID))
                .thenReturn(new BarberResponse(BARBER_ID, "Teste", "test@example.test", "11900000000", null, true));
    }

    @Test
    void requiresAdminAuthenticationForBarberResource() throws Exception {
        mockMvc.perform(route(HttpMethod.GET, "/api/v1/barbers/" + BARBER_ID, false))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void sameShopAdminCanReadAndModifyWithoutContextPrefix() throws Exception {
        when(barbers.findById(BARBER_ID)).thenReturn(Optional.of(barber(BARBER_ID, ADMIN_SHOP_ID)));

        mockMvc.perform(route(HttpMethod.GET, "/api/v1/barbers/" + BARBER_ID, false)
                        .header("Authorization", "Bearer valid-test-token"))
                .andExpect(status().isOk());
        mockMvc.perform(route(HttpMethod.DELETE, "/api/v1/barbers/" + BARBER_ID, false)
                        .header("Authorization", "Bearer valid-test-token"))
                .andExpect(status().isNoContent());
    }

    @Test
    void otherShopAdminCannotReadOrModifyWithoutContextPrefix() throws Exception {
        when(barbers.findById(BARBER_ID)).thenReturn(Optional.of(barber(BARBER_ID, FOREIGN_SHOP_ID)));

        mockMvc.perform(route(HttpMethod.GET, "/api/v1/barbers/" + BARBER_ID, false)
                        .header("Authorization", "Bearer valid-test-token"))
                .andExpect(status().isForbidden());
        mockMvc.perform(route(HttpMethod.DELETE, "/api/v1/barbers/" + BARBER_ID, false)
                        .header("Authorization", "Bearer valid-test-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void sameShopAdminCanReadAndModifyWithContextPrefix() throws Exception {
        when(barbers.findById(BARBER_ID)).thenReturn(Optional.of(barber(BARBER_ID, ADMIN_SHOP_ID)));

        mockMvc.perform(route(HttpMethod.GET, "/api/v1/barbers/" + BARBER_ID, true)
                        .header("Authorization", "Bearer valid-test-token"))
                .andExpect(status().isOk());
        mockMvc.perform(route(HttpMethod.DELETE, "/api/v1/barbers/" + BARBER_ID, true)
                        .header("Authorization", "Bearer valid-test-token"))
                .andExpect(status().isNoContent());
    }

    @Test
    void otherShopAdminCannotReadOrModifyWithContextPrefix() throws Exception {
        when(barbers.findById(BARBER_ID)).thenReturn(Optional.of(barber(BARBER_ID, FOREIGN_SHOP_ID)));

        mockMvc.perform(route(HttpMethod.GET, "/api/v1/barbers/" + BARBER_ID, true)
                        .header("Authorization", "Bearer valid-test-token"))
                .andExpect(status().isForbidden());
        mockMvc.perform(route(HttpMethod.DELETE, "/api/v1/barbers/" + BARBER_ID, true)
                        .header("Authorization", "Bearer valid-test-token"))
                .andExpect(status().isForbidden());
    }

    private MockHttpServletRequestBuilder route(HttpMethod method, String servletPath, boolean withContextPath) {
        String requestUri = withContextPath ? CONTEXT_PATH + servletPath : servletPath;
        MockHttpServletRequestBuilder request = request(method, requestUri).servletPath(servletPath);
        if (withContextPath) {
            request.contextPath(CONTEXT_PATH);
        }
        return request;
    }

    private AdminPrincipal adminPrincipal(UUID barbershopId) {
        BarbershopEntity shop = new BarbershopEntity(barbershopId, "Test Shop", true);
        AdminUserEntity user = new AdminUserEntity(shop, "Test Admin", "admin@example.test", "hash", true);
        AdminSessionEntity session = new AdminSessionEntity(user, "token-hash", LocalDateTime.now().plusDays(1));
        return new AdminPrincipal(user, session);
    }

    private BarberEntity barber(UUID barberId, UUID barbershopId) {
        BarberEntity barber = new BarberEntity("Test Barber", "barber@example.test", "11900000000", null, true);
        barber.setId(barberId);
        barber.setBarbershop(new BarbershopEntity(barbershopId, "Test Shop", true));
        return barber;
    }
}
