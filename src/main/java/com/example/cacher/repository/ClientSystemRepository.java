package com.example.cacher.repository;
import com.example.cacher.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface ClientSystemRepository extends JpaRepository<ClientSystem, Long> {
    Optional<ClientSystem> findByCode(String code);
    org.springframework.data.domain.Page<ClientSystem> findByCodeContainingIgnoreCase(String code, org.springframework.data.domain.Pageable page);
    boolean existsByCodeIgnoreCaseAndIdNot(String code, Long id);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select c from ClientSystem c where c.id = :id")
    Optional<ClientSystem> findLockedById(@org.springframework.data.repository.query.Param("id") Long id);
}
