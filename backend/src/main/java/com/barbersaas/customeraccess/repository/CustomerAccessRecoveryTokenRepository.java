package com.barbersaas.customeraccess.repository;

import com.barbersaas.customeraccess.entity.CustomerAccessRecoveryTokenEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CustomerAccessRecoveryTokenRepository
        extends JpaRepository<CustomerAccessRecoveryTokenEntity, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select token from CustomerAccessRecoveryTokenEntity token where token.tokenHash = :tokenHash")
    Optional<CustomerAccessRecoveryTokenEntity> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);
}
