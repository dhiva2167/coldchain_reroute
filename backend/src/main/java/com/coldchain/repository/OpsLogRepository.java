package com.coldchain.repository;

import com.coldchain.model.OpsLogEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OpsLogRepository extends JpaRepository<OpsLogEntry, Long> {
    List<OpsLogEntry> findTop35ByOrderByIdDesc();
}
