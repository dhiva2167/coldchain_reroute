package com.coldchain.dto;

import java.util.List;

public record BenchmarkReport(
        int episodes,
        int totalStopsEvaluated,
        double totalCargoValueUsd,
        String solverEngine,
        List<StrategyResult> strategies
) {
    public record StrategyResult(
            String strategy,
            int spoiledStops,
            double spoilageRatePct,
            int lateSlaMisses,
            double cargoLostUsd,
            double cargoPreservedUsd,
            double p50SolveMs,
            double p95SolveMs,
            int duplicateAssignments
    ) {
    }
}
