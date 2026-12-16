package com.coldchain.dto;

import com.coldchain.model.StopStatus;
import com.coldchain.model.TruckHealth;

import java.util.List;

public record FleetSnapshotDto(
        long planVersion,
        double simMinute,
        boolean simulationRunning,
        int speedMultiplier,
        double depotLat,
        double depotLng,
        List<TruckView> trucks,
        List<StopView> stops,
        List<IncidentView> recentIncidents,
        OpsMetricsView opsMetrics,
        RerouteSummary lastReroute
) {
    public record TruckView(
            String id,
            String name,
            String driverName,
            String driverPhone,
            double lat,
            double lng,
            double currentTempC,
            double maxTempC,
            double tempSlopeCPerMin,
            int capacityKg,
            int usedCapacityKg,
            int delayMinutes,
            TruckHealth health,
            Double minutesBeforeSpoil,
            List<double[]> roadWaypoints
    ) {
    }

    public record StopView(
            String id,
            String name,
            String cargoType,
            double lat,
            double lng,
            int demandKg,
            double cargoValueUsd,
            double maxTempC,
            int windowStartMin,
            int windowEndMin,
            String assignedTruckId,
            int sequenceOrder,
            double etaMin,
            StopStatus status
    ) {
    }

    public record IncidentView(
            String id,
            String idempotencyKey,
            String rawMessage,
            String status,
            ParsedIncident parsed,
            RerouteSummary reroute,
            boolean cacheHit,
            String createdAt
    ) {
    }

    public record OpsMetricsView(
            int totalTrucks,
            double atRiskCargoUsd,
            double totalCargoSavedUsd,
            int totalReroutes,
            double avgSolveMs,
            int optimisticConflicts,
            int idempotencyHits,
            long dlqOpenCount
    ) {
    }
}
