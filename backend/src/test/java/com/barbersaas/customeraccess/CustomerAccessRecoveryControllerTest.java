package com.barbersaas.customeraccess;

import com.barbersaas.auth.AdminPrincipal;
import com.barbersaas.auth.entity.AdminUserEntity;
import com.barbersaas.barbershops.entity.BarbershopEntity;
import com.barbersaas.customeraccess.dto.CustomerAccessRecoveryLinkResponse;
import com.barbersaas.customeraccess.dto.IssueCustomerAccessRecoveryRequest;
import com.barbersaas.customeraccess.dto.RedeemCustomerAccessRecoveryRequest;
import com.barbersaas.customeraccess.controller.CustomerAccessRecoveryController;
import com.barbersaas.customeraccess.service.CustomerAccessCookie;
import com.barbersaas.customeraccess.service.CustomerAccessRecoveryService;
import com.barbersaas.customeraccess.service.IssuedCustomerAccessSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerAccessRecoveryControllerTest {
    private static final UUID SHOP_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID BARBER_ID = UUID.randomUUID();
    private static final UUID APPOINTMENT_ID = UUID.randomUUID();

    @Mock private CustomerAccessRecoveryService recovery;

    @Test
    void adminRecoveryIsBoundToTheAuthenticatedBarbershopAndAdmin() {
        CustomerAccessRecoveryController controller = controller();
        AdminPrincipal principal = adminPrincipal();
        when(recovery.issueLink(BARBER_ID, SHOP_ID, ADMIN_ID, CUSTOMER_ID, List.of(APPOINTMENT_ID)))
                .thenReturn(new CustomerAccessRecoveryLinkResponse(
                        "/?recoveryToken=one-time", LocalDateTime.of(2026, 10, 18, 9, 15)));

        var response = controller.issueRecoveryLink(
                BARBER_ID, CUSTOMER_ID, new IssueCustomerAccessRecoveryRequest(List.of(APPOINTMENT_ID)), principal);

        assertEquals(200, response.getStatusCode().value());
        assertEquals("/?recoveryToken=one-time", response.getBody().link());
        verify(recovery).issueLink(BARBER_ID, SHOP_ID, ADMIN_ID, CUSTOMER_ID, List.of(APPOINTMENT_ID));
    }

    @Test
    void redemptionSetsOnlyTheHttpOnlySessionCookieAndDoesNotReturnItsSecret() {
        CustomerAccessRecoveryController controller = controller();
        when(recovery.redeem("single-use-token"))
                .thenReturn(new IssuedCustomerAccessSession(UUID.randomUUID(), CUSTOMER_ID, SHOP_ID,
                        "session-secret-for-cookie"));

        var response = controller.redeem(new RedeemCustomerAccessRecoveryRequest("single-use-token"));

        assertEquals(204, response.getStatusCode().value());
        String setCookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertTrue(setCookie.contains("barber_customer_access="));
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("SameSite=Lax"));
        assertFalse(setCookie.contains("Domain="));
        assertEquals(null, response.getBody());
    }

    private CustomerAccessRecoveryController controller() {
        return new CustomerAccessRecoveryController(recovery, new CustomerAccessCookie(false));
    }

    private static AdminPrincipal adminPrincipal() {
        BarbershopEntity shop = new BarbershopEntity(SHOP_ID, "Jhow", true);
        AdminUserEntity user = new AdminUserEntity(shop, "Admin", "admin@example.test", "hash", true);
        ReflectionTestUtils.setField(user, "id", ADMIN_ID);
        return new AdminPrincipal(user, null);
    }
}
