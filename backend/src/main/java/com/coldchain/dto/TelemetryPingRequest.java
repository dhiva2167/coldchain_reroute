package com.coldchain.dto;

import jakarta.validation.constraints.NotBlank;

public record TelemetryPingRequest(
        @NotBlank String truckId,
        Double lat,
        Double lng,
        double currentTempC,
        double tempSlopeCPerMin,
        Integer delayMinutes
) {
}
