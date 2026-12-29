package com.example.cacher.repository;
import com.example.cacher.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface ResponseCacheRepository extends JpaRepository<ResponseCache, Long> {
    boolean existsByServiceUsageId(Long usageId);
    java.util.List<ResponseCache> findByCacheKeyAndServiceUsageExternalServiceId(
            String key, Long externalServiceId);

    default Optional<ResponseCache> findExactKey(String key, Long externalServiceId) {
        // SQL Server equality may ignore trailing spaces even with a binary collation.
        var matches = findByCacheKeyAndServiceUsageExternalServiceId(key, externalServiceId)
                .stream().filter(entry -> key.equals(entry.getCacheKey())).toList();
        if (matches.size() > 1) throw new org.springframework.dao.IncorrectResultSizeDataAccessException(1, matches.size());
        return matches.stream().findFirst();
    }

    @org.springframework.data.jpa.repository.Query("""
        select r.id from ResponseCache r where r.serviceUsage.id = :usageId
        and (:expireAll = true or r.createdAt is null or r.createdAt <= :cutoff)
        order by r.id
        """)
    java.util.List<Long> findExpiredIds(
        @org.springframework.data.repository.query.Param("usageId") Long usageId,
        @org.springframework.data.repository.query.Param("expireAll") boolean expireAll,
        @org.springframework.data.repository.query.Param("cutoff") java.time.Instant cutoff,
        org.springframework.data.domain.Pageable page);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from ResponseCache r where r.id in :ids")
    int deleteExpiredIds(@org.springframework.data.repository.query.Param("ids") java.util.List<Long> ids);
}
