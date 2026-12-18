package com.barbersaas.auth;

public class AdminLoginRateLimitStorageException extends RuntimeException {
    public AdminLoginRateLimitStorageException(Throwable cause) {
        super("O serviço de autenticação está temporariamente indisponível.", cause);
    }
}
