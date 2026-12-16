package com.coldchain.repository;

import com.coldchain.model.FleetState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface FleetStateRepository extends JpaRepository<FleetState, Long> {

    @Modifying
    @Query("UPDATE FleetState f SET f.optimisticConflicts = f.optimisticConflicts + 1 WHERE f.id = 1")
    void incrementOptimisticConflicts();
}
