package com.coldchain.dto;

import java.util.List;

public record RerouteSummary(
        long planVersion,
        double solveLatencyMs,
        int rescuedStopsCount,
        double cargoValueSavedUsd,
        int unservedStopsCount,
        List<StopMove> moves,
        String notes
) {
    public record StopMove(
            String stopId,
            String stopName,
            String cargoType,
            double cargoValueUsd,
            String fromTruckId,
            String toTruckId,
            String reason
    ) {
    }
}
