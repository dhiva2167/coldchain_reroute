package com.coldchain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record IncidentSubmitRequest(
        @NotBlank @Size(min = 3, max = 1000) String message,
        String truckHint,
        String driverPhone,
        String idempotencyKey
) {
}
