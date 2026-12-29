package com.example.cacher.repository;

import com.example.cacher.entity.ServiceUsage;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Optional;

public interface ServiceUsageRepository extends JpaRepository<ServiceUsage, Long> {
    boolean existsByClientSystemId(Long clientId);
    boolean existsByExternalServiceId(Long externalServiceId);
    @Query("select u.id from ServiceUsage u where u.clientSystem.id=:clientId and u.externalService.id=:serviceId order by u.id")
    java.util.List<Long> findPairIds(@Param("clientId") Long clientId, @Param("serviceId") Long serviceId);
    @EntityGraph(attributePaths = {"clientSystem", "externalService"})
    @Query("select u from ServiceUsage u where (:clientId is null or u.clientSystem.id=:clientId) and (:serviceId is null or u.externalService.id=:serviceId)")
    org.springframework.data.domain.Page<ServiceUsage> search(@Param("clientId") Long clientId,
            @Param("serviceId") Long serviceId, org.springframework.data.domain.Pageable pageable);

    boolean existsByClientSystemIdAndExternalServiceIdAndIdNot(Long clientId, Long externalServiceId, Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select u from ServiceUsage u join fetch u.externalService e
        where e.code = :code and u.clientSystem.id = :clientId
          and (u.effectiveDate is null or u.effectiveDate <= :now)
          and (u.endDate is null or u.endDate > :now)
        """)
    Optional<ServiceUsage> findLockedUsage(@Param("code") String code,
        @Param("clientId") Long clientId, @Param("now") Instant now);

    @Query("select u.id from ServiceUsage u where u.id > :afterId order by u.id")
    java.util.List<Long> findIdsAfter(@Param("afterId") long afterId, org.springframework.data.domain.Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from ServiceUsage u join fetch u.externalService where u.id = :id")
    Optional<ServiceUsage> findLockedById(@Param("id") Long id);
    @Query("select u.externalService.id from ServiceUsage u where u.id = :id")
    Optional<Long> findExternalServiceId(@Param("id") Long id);
}
