package com.example.cacher.repository;

import com.example.cacher.entity.ExternalService;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface ExternalServiceRepository extends JpaRepository<ExternalService, Long> {
    Optional<ExternalService> findByCode(String code);
    org.springframework.data.domain.Page<ExternalService> findByCodeContainingIgnoreCase(String code, org.springframework.data.domain.Pageable page);
    boolean existsByCodeIgnoreCaseAndIdNot(String code, Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from ExternalService e where e.code = :code")
    Optional<ExternalService> findLockedByCode(@Param("code") String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from ExternalService e where e.id = :id")
    Optional<ExternalService> findLockedById(@Param("id") Long id);
}
