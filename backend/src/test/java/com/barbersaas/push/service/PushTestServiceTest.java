package com.barbersaas.push.service;

import com.barbersaas.exception.BusinessException;
import com.barbersaas.push.dto.PushSubscriptionRequest;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PushTestServiceTest {

    @Test
    void storesTheLatestLocalTestSubscription() {
        PushTestProperties properties = enabledProperties();
        WebPushService webPush = Mockito.mock(WebPushService.class);
        PushTestService service = new PushTestService(properties, webPush);
        PushSubscriptionRequest first = new PushSubscriptionRequest(
                "https://push.example.test/first", "key-1", "auth-1");
        PushSubscriptionRequest latest = new PushSubscriptionRequest(
                "https://push.example.test/latest", "key-2", "auth-2");
        service.save(first);
        service.save(latest);

        verifyNoInteractions(webPush);
        assertEquals(latest, service.subscription());
    }

    @Test
    void rejectsSubscriptionsWithoutBrowserKeys() {
        PushTestService service = new PushTestService(
                enabledProperties(), Mockito.mock(WebPushService.class));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.save(new PushSubscriptionRequest(
                        "https://push.example.test/subscription", "", "")));

        assertEquals("Subscription de teste inválida.", exception.getMessage());
    }

    private PushTestProperties enabledProperties() {
        PushTestProperties properties = new PushTestProperties();
        properties.setEnabled(true);
        return properties;
    }
}
