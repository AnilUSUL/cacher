package com.example.cacher.repository;

import com.example.cacher.entity.ResponseItemPathValue;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ResponseItemPathValueRepository extends JpaRepository<ResponseItemPathValue, Long> {
    List<ResponseItemPathValue> findByResponseKeyPatternIdInOrderByIdAsc(List<Long> ids);
    List<ResponseItemPathValue> findByResponseKeyPatternIdOrderByIdAsc(Long responseKeyPatternId);
}
