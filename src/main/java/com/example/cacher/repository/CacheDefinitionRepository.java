package com.example.cacher.repository;

import com.example.cacher.entity.CacheDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface CacheDefinitionRepository extends JpaRepository<CacheDefinition, Long> {
    boolean existsByServiceUsageId(Long usageId);
    List<CacheDefinition> findByServiceUsageIdOrderByIdAsc(Long serviceUsageId);
}
