package com.coldchain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Global shift state row with @Version optimistic locking.
 * If two route updates race at the exact same millisecond, Hibernate catches
 * the stale version and throws OptimisticLockingFailureException.
 */
@Entity
@Table(name = "fleet_state")
public class FleetState {

    @Id
    private Long id = 1L;

    @Version
    private long planVersion;

    private double simMinute = 30.0;
    private boolean simulationRunning = true;
    private int speedMultiplier = 1;

    private double totalCargoSavedUsd = 0.0;
    private int totalReroutes = 0;
    private double totalSolveMs = 0.0;
    private int optimisticConflicts = 0;
    private int idempotencyHits = 0;

    @Lob
    @Column(columnDefinition = "TEXT")
    private String lastRerouteJson;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public long getPlanVersion() {
        return planVersion;
    }

    public void setPlanVersion(long planVersion) {
        this.planVersion = planVersion;
    }

    public double getSimMinute() {
        return simMinute;
    }

    public void setSimMinute(double simMinute) {
        this.simMinute = simMinute;
    }

    public boolean isSimulationRunning() {
        return simulationRunning;
    }

    public void setSimulationRunning(boolean simulationRunning) {
        this.simulationRunning = simulationRunning;
    }

    public int getSpeedMultiplier() {
        return speedMultiplier;
    }

    public void setSpeedMultiplier(int speedMultiplier) {
        this.speedMultiplier = speedMultiplier;
    }

    public double getTotalCargoSavedUsd() {
        return totalCargoSavedUsd;
    }

    public void setTotalCargoSavedUsd(double totalCargoSavedUsd) {
        this.totalCargoSavedUsd = totalCargoSavedUsd;
    }

    public int getTotalReroutes() {
        return totalReroutes;
    }

    public void setTotalReroutes(int totalReroutes) {
        this.totalReroutes = totalReroutes;
    }

    public double getTotalSolveMs() {
        return totalSolveMs;
    }

    public void setTotalSolveMs(double totalSolveMs) {
        this.totalSolveMs = totalSolveMs;
    }

    public int getOptimisticConflicts() {
        return optimisticConflicts;
    }

    public void setOptimisticConflicts(int optimisticConflicts) {
        this.optimisticConflicts = optimisticConflicts;
    }

    public int getIdempotencyHits() {
        return idempotencyHits;
    }

    public void setIdempotencyHits(int idempotencyHits) {
        this.idempotencyHits = idempotencyHits;
    }

    public String getLastRerouteJson() {
        return lastRerouteJson;
    }

    public void setLastRerouteJson(String lastRerouteJson) {
        this.lastRerouteJson = lastRerouteJson;
    }
}
