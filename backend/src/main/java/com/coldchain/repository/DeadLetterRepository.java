package com.coldchain.repository;

import com.coldchain.model.DeadLetterEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DeadLetterRepository extends JpaRepository<DeadLetterEvent, String> {
    List<DeadLetterEvent> findAllByOrderByCreatedAtDesc();
    long countByReplayedFalse();
}
