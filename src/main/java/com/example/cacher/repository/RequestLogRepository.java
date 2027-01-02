package com.example.cacher.repository;
import com.example.cacher.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
public interface RequestLogRepository extends JpaRepository<RequestLog, RequestLogId> {
    Slice<RequestLog> findByClientSystemCodeAndExternalServiceCodeOrderByQueryDateDescIdDesc(
            String clientSystemCode, String externalServiceCode, Pageable pageable);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("""
        update RequestLog l set l.responseCache = null, l.version = l.version + 1
        where l.responseCache.id in :ids
        """)
    int detachCacheReferences(@org.springframework.data.repository.query.Param("ids") java.util.List<Long> ids);
}
