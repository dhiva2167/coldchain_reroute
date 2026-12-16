package com.coldchain.dto;

import com.coldchain.model.IncidentType;

public record ParsedIncident(
        String truckId,
        IncidentType incidentType,
        int extraDelayMin,
        double tempSlopeCPerMin,
        boolean coolingFailed,
        String blockedArea,
        double confidence,
        String parserMode,
        String reasoning
) {
}
