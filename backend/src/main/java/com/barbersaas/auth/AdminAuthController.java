package com.barbersaas.auth;

import com.barbersaas.auth.dto.AdminLoginRequest;
import com.barbersaas.auth.dto.AdminLoginResponse;
import com.barbersaas.auth.dto.AdminUserResponse;
import com.barbersaas.config.ClientIpResolver;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AdminAuthController {
    private final AdminAuthService authService;
    private final ClientIpResolver clientIpResolver;

    public AdminAuthController(AdminAuthService authService, ClientIpResolver clientIpResolver) {
        this.authService = authService;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/login")
    public AdminLoginResponse login(@Valid @RequestBody AdminLoginRequest request, HttpServletRequest servletRequest) {
        return authService.login(request.getEmail(), request.getPassword(), clientIpResolver.resolve(servletRequest));
    }

    @GetMapping("/me")
    public AdminUserResponse me(Authentication authentication) {
        AdminPrincipal principal = (AdminPrincipal) authentication.getPrincipal();
        return authService.toUserResponse(principal.user());
    }

    @PostMapping("/logout")
    public void logout(Authentication authentication) {
        AdminPrincipal principal = (AdminPrincipal) authentication.getPrincipal();
        authService.logout(principal.session());
    }
}
