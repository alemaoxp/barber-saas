package com.barbersaas.customeraccess.repository;

import com.barbersaas.customeraccess.entity.CustomerAccessSessionEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CustomerAccessSessionRepository extends JpaRepository<CustomerAccessSessionEntity, UUID> {
    Optional<CustomerAccessSessionEntity> findByTokenHashAndBarbershopId(String tokenHash, UUID barbershopId);

    Optional<CustomerAccessSessionEntity> findByTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select session from CustomerAccessSessionEntity session where session.tokenHash = :tokenHash")
    Optional<CustomerAccessSessionEntity> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);
}
