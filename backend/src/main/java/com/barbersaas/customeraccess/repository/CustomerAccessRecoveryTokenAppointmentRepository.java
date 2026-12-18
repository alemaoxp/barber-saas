package com.barbersaas.customeraccess.repository;

import com.barbersaas.customeraccess.entity.CustomerAccessRecoveryTokenAppointmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CustomerAccessRecoveryTokenAppointmentRepository
        extends JpaRepository<CustomerAccessRecoveryTokenAppointmentEntity, UUID> {
    List<CustomerAccessRecoveryTokenAppointmentEntity> findAllByRecoveryTokenId(UUID recoveryTokenId);
}
