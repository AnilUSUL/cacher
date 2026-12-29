package com.example.cacher.repository;

import com.example.cacher.entity.ExternalSystem;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface ExternalSystemRepository extends JpaRepository<ExternalSystem, Long> {
    Optional<ExternalSystem> findByCode(String code);
}
