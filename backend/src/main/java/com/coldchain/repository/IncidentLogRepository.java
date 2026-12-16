package com.coldchain.repository;

import com.coldchain.model.IncidentLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface IncidentLogRepository extends JpaRepository<IncidentLog, String> {
    Optional<IncidentLog> findByIdempotencyKey(String idempotencyKey);
    List<IncidentLog> findTop12ByOrderByCreatedAtDesc();
}
