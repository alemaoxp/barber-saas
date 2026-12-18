package com.barbersaas.push.controller;

import com.barbersaas.push.dto.PushPublicKeyResponse;
import com.barbersaas.push.dto.PushSubscriptionRequest;
import com.barbersaas.push.service.WebPushService;
import com.barbersaas.customeraccess.service.CustomerAccessCookie;
import com.barbersaas.customeraccess.service.CustomerAccessSessionService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.CookieValue;

@RestController
@RequestMapping("/api/public/push")
public class PublicPushController {

    private final WebPushService webPushService;
    private final CustomerAccessSessionService customerAccessSessionService;

    public PublicPushController(WebPushService webPushService,
                                CustomerAccessSessionService customerAccessSessionService) {
        this.webPushService = webPushService;
        this.customerAccessSessionService = customerAccessSessionService;
    }

    @GetMapping("/public-key")
    public PushPublicKeyResponse publicKey() {
        return new PushPublicKeyResponse(webPushService.publicKey());
    }

    @PostMapping("/subscriptions")
    public ResponseEntity<Void> save(@Valid @RequestBody PushSubscriptionRequest request,
                                     @CookieValue(name = CustomerAccessCookie.NAME, required = false) String sessionToken) {
        var session = customerAccessSessionService.requireActiveAnywhere(sessionToken);
        webPushService.save(request, session.getCustomerId(), session.getId());
        return ResponseEntity.noContent().build();
    }
}
