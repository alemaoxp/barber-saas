package com.barbersaas.auth;

public class AdminLoginRateLimitExceededException extends RuntimeException {
    private final int retryAfterSeconds;

    public AdminLoginRateLimitExceededException(int retryAfterSeconds) {
        super("Muitas tentativas. Aguarde antes de tentar novamente.");
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
