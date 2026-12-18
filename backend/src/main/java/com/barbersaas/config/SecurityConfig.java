package com.barbersaas.config;

import com.barbersaas.auth.AdminAuthenticationFilter;
import com.barbersaas.auth.AdminLoginRateLimitFilter;
import com.barbersaas.auth.BarbershopAccessFilter;
import com.barbersaas.appointments.controller.PublicAppointmentRateLimitFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@Profile("!bootstrap")
@EnableConfigurationProperties(com.barbersaas.auth.AdminAuthProperties.class)
public class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AdminAuthenticationFilter adminAuthenticationFilter,
            AdminLoginRateLimitFilter adminLoginRateLimitFilter,
            PublicAppointmentRateLimitFilter publicAppointmentRateLimitFilter,
            BarbershopAccessFilter barbershopAccessFilter,
            CustomerAccessOriginFilter customerAccessOriginFilter) throws Exception {
        return http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint((request, response, authException) ->
                                response.sendError(401))
                )
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/hello").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/barbers/*/services").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/barbers/*/available-slots").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/appointments").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/appointments").permitAll()
                        .requestMatchers(HttpMethod.DELETE, "/api/public/appointments/*").permitAll()
                        .requestMatchers(HttpMethod.PUT, "/api/public/appointments/*/reminder-consent").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/customer-access/logout").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/customer-access/recovery/redeem").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/public/push/public-key").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/push/subscriptions").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/customers/*/availability-interests").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/v1/customers/*/availability-interests/active").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/v1/customers/*/availability-interests/*").permitAll()
                        .requestMatchers(HttpMethod.DELETE,
                                "/api/v1/customers/*/availability-interests/*").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/customers/*/availability-interests/*/accept").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/v1/customers/*/availability-interests/*/opportunities").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/dev/push/public-key").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/dev/push/subscription").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/dev/push/send").hasRole("ADMIN")
                        .requestMatchers("/api/admin/fixed-appointments/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/auth/me").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/auth/logout").hasRole("ADMIN")
                        .requestMatchers("/api/v1/barbers/**").hasRole("ADMIN")
                        .anyRequest().denyAll()
                )
                .addFilterBefore(adminAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(adminLoginRateLimitFilter, AdminAuthenticationFilter.class)
                .addFilterBefore(publicAppointmentRateLimitFilter, AdminAuthenticationFilter.class)
                .addFilterBefore(customerAccessOriginFilter, AdminAuthenticationFilter.class)
                .addFilterAfter(barbershopAccessFilter, AdminAuthenticationFilter.class)
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    FilterRegistrationBean<BarbershopAccessFilter> barbershopAccessServletRegistration(BarbershopAccessFilter filter) {
        FilterRegistrationBean<BarbershopAccessFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    FilterRegistrationBean<AdminLoginRateLimitFilter> adminLoginRateLimitServletRegistration(
            AdminLoginRateLimitFilter filter) {
        FilterRegistrationBean<AdminLoginRateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    FilterRegistrationBean<PublicAppointmentRateLimitFilter> publicAppointmentRateLimitServletRegistration(
            PublicAppointmentRateLimitFilter filter) {
        FilterRegistrationBean<PublicAppointmentRateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
}
