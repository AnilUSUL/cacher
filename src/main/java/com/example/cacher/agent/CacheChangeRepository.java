package com.example.cacher.agent;

import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface CacheChangeRepository extends JpaRepository<CacheChange, String>, JpaSpecificationExecutor<CacheChange> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CacheChange c where c.id=:id")
    Optional<CacheChange> findLocked(@Param("id") String id);

}
