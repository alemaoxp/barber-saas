package com.barbersaas.auth;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HexFormat;

@Component
public class AdminLoginHmacKey {
    private static final int MINIMUM_SECRET_BYTES = 32;
    private static final String ALGORITHM = "HmacSHA256";
    private final byte[] secret;

    public AdminLoginHmacKey(AdminAuthProperties properties, Environment environment) {
        String configured = properties.getRateLimit().getHmacSecret();
        if (configured == null || configured.isBlank()) {
            if (environment.acceptsProfiles(Profiles.of("prod"))) {
                throw new IllegalStateException("ADMIN_LOGIN_RATE_LIMIT_HMAC_SECRET é obrigatório em produção.");
            }
            this.secret = new byte[MINIMUM_SECRET_BYTES];
            new SecureRandom().nextBytes(this.secret);
            return;
        }

        byte[] bytes = configured.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MINIMUM_SECRET_BYTES) {
            throw new IllegalStateException("A chave HMAC do rate limit deve ter ao menos 32 bytes.");
        }
        this.secret = bytes.clone();
    }

    public String ipKey(String remoteAddress) {
        return digest("ip\u0000" + requireRemoteAddress(remoteAddress));
    }

    public String publicAppointmentIpKey(String remoteAddress, int windowMinutes) {
        if (windowMinutes < 1) throw new IllegalArgumentException("Janela de rate limit inválida.");
        return digest("public-appointments-ip\u0000" + windowMinutes + "\u0000"
                + requireRemoteAddress(remoteAddress));
    }

    public String emailIpKey(String normalizedEmail, String remoteAddress) {
        if (normalizedEmail == null || normalizedEmail.isBlank()) {
            throw new IllegalArgumentException("E-mail inválido para proteção de login.");
        }
        return digest("email-ip\u0000" + normalizedEmail + "\u0000" + requireRemoteAddress(remoteAddress));
    }

    private String requireRemoteAddress(String remoteAddress) {
        if (remoteAddress == null || remoteAddress.isBlank()) {
            throw new IllegalArgumentException("Endereço remoto indisponível.");
        }
        return remoteAddress;
    }

    private String digest(String value) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Não foi possível preparar a proteção de login.");
        }
    }
}
