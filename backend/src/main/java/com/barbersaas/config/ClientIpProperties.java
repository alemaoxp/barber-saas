package com.barbersaas.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.client-ip")
public class ClientIpProperties {
    private String forwardedHeader = "X-Forwarded-For";
    private String trustedProxies = "";

    public String getForwardedHeader() {
        return forwardedHeader;
    }

    public void setForwardedHeader(String forwardedHeader) {
        this.forwardedHeader = forwardedHeader;
    }

    public String getTrustedProxies() {
        return trustedProxies;
    }

    public void setTrustedProxies(String trustedProxies) {
        this.trustedProxies = trustedProxies;
    }
}
