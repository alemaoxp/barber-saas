package com.barbersaas.customeraccess;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Duration;
import java.time.LocalDateTime;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import jakarta.servlet.http.Cookie;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("local")
@AutoConfigureMockMvc
class CustomerAccessAuthorizationIntegrationTest {
    private static final String PHONE = "11987654321";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc http;

    @Autowired
    private ObjectMapper json;

    private UUID barbershopId;
    private UUID barberId;
    private UUID customerId;
    private UUID serviceId;
    private UUID scheduleId;
    private LocalDate bookingDate;
    private UUID legacyAppointmentId;

    @BeforeEach
    void setUp() {
        barbershopId = UUID.randomUUID();
        barberId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        scheduleId = UUID.randomUUID();
        legacyAppointmentId = UUID.randomUUID();
        bookingDate = LocalDate.now().plusDays(5);

        jdbc.update("INSERT INTO barbershops (id,name,active) VALUES (?, 'Customer access fixture', true)", barbershopId);
        jdbc.update("INSERT INTO barbers (id,name,email,phone,active,barbershop_id) VALUES (?, 'Access barber', ?, 'test', true, ?)",
                barberId, barberId + "@example.test", barbershopId);
        jdbc.update("INSERT INTO customers (id,name,phone,active,barbershop_id) VALUES (?, 'Access customer', ?, true, ?)",
                customerId, PHONE, barbershopId);
        jdbc.update("INSERT INTO services (id,name,duration_minutes,price,active,barbershop_id) VALUES (?, 'Access service', 30, 40, true, ?)",
                serviceId, barbershopId);
        jdbc.update("INSERT INTO barber_schedules (id,barber_id,max_booking_days,default_break_minutes) VALUES (?, ?, 60, 0)",
                scheduleId, barberId);

        for (var day : java.time.DayOfWeek.values()) {
            UUID weeklyId = UUID.randomUUID();
            jdbc.update("INSERT INTO weekly_schedule "
                            + "(id,barber_schedule_id,day_of_week,start_time,end_time,working_day,configuration_mode,default_duration_minutes) "
                            + "VALUES (?, ?, ?, '09:00', '20:00', true, 'MANUAL', 30)",
                    weeklyId, scheduleId, day.name());
            for (int minute = 9 * 60; minute < 20 * 60; minute += 30) {
                jdbc.update("INSERT INTO weekly_schedule_slots (id,weekly_schedule_id,slot_time) VALUES (?, ?, ?)",
                        UUID.randomUUID(), weeklyId, LocalTime.of(minute / 60, minute % 60));
            }
        }

        jdbc.update("INSERT INTO appointments "
                        + "(id,customer_id,barber_id,total_price,appointment_date_time,status,created_at,cancel_token,reserved_duration_minutes) "
                        + "VALUES (?, ?, ?, 40, ?, 'SCHEDULED', now(), ?, 30)",
                legacyAppointmentId, customerId, barberId, bookingDate.atTime(9, 0), "legacy-" + legacyAppointmentId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM customer_access_session_appointments WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM customer_access_recovery_token_appointments WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM customer_access_recovery_tokens WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM push_subscriptions WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM customer_access_sessions WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM availability_interests WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM appointment_services WHERE service_id = ?", serviceId);
        jdbc.update("DELETE FROM appointments WHERE customer_id = ?", customerId);
        jdbc.update("DELETE FROM weekly_schedule_slots WHERE weekly_schedule_id IN "
                + "(SELECT id FROM weekly_schedule WHERE barber_schedule_id = ?)", scheduleId);
        jdbc.update("DELETE FROM weekly_schedule WHERE barber_schedule_id = ?", scheduleId);
        jdbc.update("DELETE FROM barber_schedules WHERE id = ?", scheduleId);
        jdbc.update("DELETE FROM services WHERE id = ?", serviceId);
        jdbc.update("DELETE FROM customers WHERE id = ?", customerId);
        jdbc.update("DELETE FROM barbers WHERE id = ?", barberId);
        jdbc.update("DELETE FROM barbershops WHERE id = ?", barbershopId);
    }

    @Test
    void phoneAloneCannotListAppointments() throws Exception {
        http.perform(get("/api/public/appointments")
                        .param("barberId", barberId.toString())
                        .param("phone", PHONE))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void publicBookingIssuesHttpOnlySessionAndListsOnlyGrantedAppointments() throws Exception {
        MvcResult booking = createBooking();

        String setCookie = booking.getResponse().getHeader("Set-Cookie");
        assertNotNull(setCookie);
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("SameSite=Lax"));
        assertTrue(setCookie.contains("Path=/"));

        String cookiePair = setCookie.split(";", 2)[0];
        String bookingId = json.readTree(booking.getResponse().getContentAsString()).get("id").asText();
        http.perform(get("/api/public/appointments")
                        .queryParam("barberId", barberId.toString())
                        .queryParam("phone", PHONE)
                        .cookie(cookie(cookiePair)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(bookingId))
                .andExpect(jsonPath("$[0].remindersEnabled").value(false))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(org.hamcrest.Matchers.not(legacyAppointmentId.toString())));
    }

    @Test
    void publicBookingResponseDoesNotExposeCancelToken() throws Exception {
        MvcResult booking = createBooking();
        assertNull(json.readTree(booking.getResponse().getContentAsString()).get("cancelToken"));
    }

    @Test
    void reminderConsentIsExplicitAndScopedToTheSessionAppointmentGrant() throws Exception {
        MvcResult booking = createBooking(LocalTime.of(10, 0), null);
        String ownerCookie = cookiePair(booking);
        String appointmentId = json.readTree(booking.getResponse().getContentAsString()).get("id").asText();
        MvcResult otherSessionBooking = createBooking(LocalTime.of(10, 30), null);
        String otherCookie = cookiePair(otherSessionBooking);

        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                        "/api/public/appointments/{appointmentId}/reminder-consent", appointmentId)
                        .queryParam("barberId", barberId.toString())
                        .cookie(cookie(ownerCookie))
                        .header("Origin", "http://127.0.0.1:63827")
                        .contentType("application/json")
                        .content("{\"enabled\":true}"))
                .andExpect(status().isNoContent());

        http.perform(get("/api/public/appointments")
                        .queryParam("barberId", barberId.toString())
                        .cookie(cookie(ownerCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].remindersEnabled").value(true));

        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                        "/api/public/appointments/{appointmentId}/reminder-consent", appointmentId)
                        .queryParam("barberId", barberId.toString())
                        .cookie(cookie(otherCookie))
                        .header("Origin", "http://127.0.0.1:63827")
                        .contentType("application/json")
                        .content("{\"enabled\":false}"))
                .andExpect(status().isUnauthorized());

        http.perform(get("/api/public/appointments")
                        .queryParam("barberId", barberId.toString())
                        .cookie(cookie(ownerCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].remindersEnabled").value(true));
    }

    @Test
    void sessionCookieSecretIsHashedAndHasIdleAndAbsoluteExpiry() throws Exception {
        MvcResult booking = createBooking();
        String cookiePair = booking.getResponse().getHeader("Set-Cookie").split(";", 2)[0];
        String rawToken = cookiePair.substring(cookiePair.indexOf('=') + 1);

        String storedHash = jdbc.queryForObject(
                "SELECT token_hash FROM customer_access_sessions WHERE customer_id = ?",
                String.class, customerId);
        LocalDateTime createdAt = jdbc.queryForObject(
                "SELECT created_at FROM customer_access_sessions WHERE customer_id = ?",
                LocalDateTime.class, customerId);
        LocalDateTime expiresAt = jdbc.queryForObject(
                "SELECT expires_at FROM customer_access_sessions WHERE customer_id = ?",
                LocalDateTime.class, customerId);
        LocalDateTime absoluteExpiresAt = jdbc.queryForObject(
                "SELECT absolute_expires_at FROM customer_access_sessions WHERE customer_id = ?",
                LocalDateTime.class, customerId);

        assertEquals(sha256Hex(rawToken), storedHash);
        assertNotEquals(rawToken, storedHash);
        assertEquals(90, Duration.between(createdAt, expiresAt).toDays());
        assertEquals(365, Duration.between(createdAt, absoluteExpiresAt).toDays());
        assertTrue(!booking.getResponse().getContentAsString().contains(rawToken));
    }

    @Test
    void anotherBrowserForSameCustomerSeesOnlyAppointmentsGrantedToItsSession() throws Exception {
        MvcResult firstBooking = createBooking(LocalTime.of(10, 0), null);
        String firstCookie = cookiePair(firstBooking);
        String firstAppointmentId = json.readTree(firstBooking.getResponse().getContentAsString()).get("id").asText();

        MvcResult sameBrowserBooking = createBooking(LocalTime.of(10, 30), firstCookie);
        assertNull(sameBrowserBooking.getResponse().getHeader("Set-Cookie"));
        String secondAppointmentId = json.readTree(sameBrowserBooking.getResponse().getContentAsString()).get("id").asText();

        http.perform(get("/api/public/appointments")
                        .queryParam("barberId", barberId.toString())
                        .queryParam("phone", PHONE)
                        .cookie(cookie(firstCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(firstAppointmentId))
                .andExpect(jsonPath("$[1].id").value(secondAppointmentId));

        MvcResult otherBrowserBooking = createBooking(LocalTime.of(11, 0), null);
        String otherCookie = cookiePair(otherBrowserBooking);
        String thirdAppointmentId = json.readTree(otherBrowserBooking.getResponse().getContentAsString()).get("id").asText();
        http.perform(get("/api/public/appointments")
                        .queryParam("barberId", barberId.toString())
                        .queryParam("phone", PHONE)
                        .cookie(cookie(otherCookie)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(thirdAppointmentId));
        assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(*) FROM customer_access_sessions WHERE customer_id = ?",
                Integer.class, customerId));
    }

    @Test
    void sessionCookieCannotAuthorizeWritesFromAnUnapprovedOrigin() throws Exception {
        MvcResult booking = createBooking(LocalTime.of(10, 0), null);
        String cookie = cookiePair(booking);

        http.perform(bookingRequest(LocalTime.of(10, 30), cookie, "https://attacker.example"))
                .andExpect(status().isForbidden());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointments WHERE customer_id = ? AND appointment_date_time <> ?",
                Integer.class, customerId, bookingDate.atTime(9, 0)));
    }

    @Test
    void expiredOrLoggedOutSessionCannotListAppointmentsAndLogoutPreservesData() throws Exception {
        MvcResult expiredBooking = createBooking(LocalTime.of(10, 0), null);
        String expiredCookie = cookiePair(expiredBooking);
        jdbc.update("UPDATE customer_access_sessions SET created_at = now() - interval '100 days', "
                        + "expires_at = now() - interval '1 second' WHERE customer_id = ?",
                customerId);
        http.perform(get("/api/public/appointments")
                        .queryParam("barberId", barberId.toString())
                        .queryParam("phone", PHONE)
                        .cookie(cookie(expiredCookie)))
                .andExpect(status().isUnauthorized());

        MvcResult booking = createBooking(LocalTime.of(10, 30), null);
        String cookie = cookiePair(booking);

        http.perform(post("/api/public/customer-access/logout")
                        .cookie(cookie(cookie))
                        .header("Origin", "http://127.0.0.1:63827"))
                .andExpect(status().isNoContent());
        assertNotNull(jdbc.queryForObject(
                "SELECT revoked_at FROM customer_access_sessions WHERE token_hash = ?",
                LocalDateTime.class, sha256Hex(cookie.substring(cookie.indexOf('=') + 1))));
        assertEquals(3, jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointments WHERE customer_id = ?",
                Integer.class, customerId));
        http.perform(get("/api/public/appointments")
                        .queryParam("barberId", barberId.toString())
                        .queryParam("phone", PHONE)
                        .cookie(cookie(cookie)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void credentialedCorsAllowsConfiguredFrontendOrigin() throws Exception {
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options(
                        "/api/public/appointments")
                        .header("Origin", "http://127.0.0.1:63827")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Access-Control-Allow-Credentials", "true"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Access-Control-Allow-Origin", "http://127.0.0.1:63827"));
    }

    @Test
    void availabilityInterestRequiresTheSessionGrantForItsAppointment() throws Exception {
        MvcResult booking = createBooking();
        String appointmentId = json.readTree(booking.getResponse().getContentAsString()).get("id").asText();
        Cookie sessionCookie = cookie(cookiePair(booking));

        http.perform(post("/api/v1/customers/{customerId}/availability-interests", customerId)
                        .cookie(sessionCookie)
                        .header("Origin", "http://127.0.0.1:63827")
                        .contentType("application/json")
                        .content("{\"appointmentId\":\"" + appointmentId + "\"}"))
                .andExpect(status().isCreated());

        http.perform(post("/api/v1/customers/{customerId}/availability-interests", customerId)
                        .cookie(sessionCookie)
                        .header("Origin", "http://127.0.0.1:63827")
                        .contentType("application/json")
                        .content("{\"appointmentId\":\"" + legacyAppointmentId + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    private MvcResult createBooking() throws Exception {
        return createBooking(LocalTime.of(10, 0), null);
    }

    private MvcResult createBooking(LocalTime time, String cookie) throws Exception {
        return http.perform(bookingRequest(time, cookie, "http://127.0.0.1:63827"))
                .andExpect(status().isCreated())
                .andReturn();
    }

    private org.springframework.test.web.servlet.RequestBuilder bookingRequest(LocalTime time, String cookie,
                                                                                String origin) {
        String request = """
                {"customerName":"Access customer","customerPhone":"%s","serviceIds":["%s"],"appointmentDateTime":"%sT%s"}
                """.formatted(PHONE, serviceId, bookingDate, time);
        var builder = post("/api/public/appointments")
                .queryParam("barberId", barberId.toString())
                .contentType("application/json")
                .header("Origin", origin)
                .content(request);
        if (cookie != null) {
            builder.cookie(cookie(cookie));
        }
        return builder;
    }

    private String cookiePair(MvcResult result) {
        return result.getResponse().getHeader("Set-Cookie").split(";", 2)[0];
    }

    private Cookie cookie(String cookiePair) {
        int equals = cookiePair.indexOf('=');
        return new Cookie(cookiePair.substring(0, equals), cookiePair.substring(equals + 1));
    }

    private String sha256Hex(String token) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest);
    }
}
