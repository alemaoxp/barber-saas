package com.barbersaas.customeraccess.service;

public class CustomerAccessDeniedException extends RuntimeException {
    public CustomerAccessDeniedException() {
        super("Acesso ao agendamento não disponível.");
    }
}
