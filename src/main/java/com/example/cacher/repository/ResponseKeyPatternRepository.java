package com.example.cacher.repository;

import com.example.cacher.entity.ResponseKeyPattern;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ResponseKeyPatternRepository extends JpaRepository<ResponseKeyPattern, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"cacheDefinition.serviceUsage.clientSystem", "cacheDefinition.serviceUsage.externalService"})
    @org.springframework.data.jpa.repository.Query("select p from ResponseKeyPattern p where (:clientId is null or p.cacheDefinition.serviceUsage.clientSystem.id=:clientId) and (:serviceId is null or p.cacheDefinition.serviceUsage.externalService.id=:serviceId)")
    org.springframework.data.domain.Page<ResponseKeyPattern> search(@org.springframework.data.repository.query.Param("clientId") Long clientId,
            @org.springframework.data.repository.query.Param("serviceId") Long serviceId, org.springframework.data.domain.Pageable pageable);
    @org.springframework.data.jpa.repository.Query("select p.cacheDefinition.serviceUsage.id from ResponseKeyPattern p where p.id=:id")
    java.util.Optional<Long> findUsageId(@org.springframework.data.repository.query.Param("id") Long id);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select p from ResponseKeyPattern p where p.id=:id")
    java.util.Optional<ResponseKeyPattern> findLockedById(@org.springframework.data.repository.query.Param("id") Long id);
    long countByCacheDefinitionServiceUsageId(Long usageId);
    List<ResponseKeyPattern> findByCacheDefinitionIdOrderByIdAsc(Long cacheDefinitionId);
}
