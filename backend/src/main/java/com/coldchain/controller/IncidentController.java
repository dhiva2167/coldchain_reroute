package com.coldchain.controller;

import com.coldchain.dto.BenchmarkReport;
import com.coldchain.dto.FleetSnapshotDto;
import com.coldchain.dto.IncidentSubmitRequest;
import com.coldchain.dto.TelemetryPingRequest;
import com.coldchain.service.BenchmarkService;
import com.coldchain.service.FleetDispatchService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class IncidentController {

    private final FleetDispatchService dispatchService;
    private final BenchmarkService benchmarkService;
    private final ObjectMapper objectMapper;

    public IncidentController(
            FleetDispatchService dispatchService,
            BenchmarkService benchmarkService,
            ObjectMapper objectMapper
    ) {
        this.dispatchService = dispatchService;
        this.benchmarkService = benchmarkService;
        this.objectMapper = objectMapper;
    }

    public record BenchmarkBody(Integer episodes) {
    }

    @PostMapping("/incidents")
    public ResponseEntity<FleetSnapshotDto.IncidentView> submitIncident(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody IncidentSubmitRequest request
    ) {
        FleetSnapshotDto.IncidentView view = dispatchService.submitIncident(request, idempotencyKey);
        return ResponseEntity.ok(view);
    }

    @PostMapping("/telemetry")
    public ResponseEntity<?> receiveTelemetry(
            @RequestHeader(value = "X-Sensor-Signature", required = false) String signature,
            @RequestBody String rawPayload
    ) {
        try {
            TelemetryPingRequest ping = objectMapper.readValue(rawPayload, TelemetryPingRequest.class);
            FleetSnapshotDto snap = dispatchService.processSignedTelemetry(
                    ping, rawPayload, signature, signature != null && !signature.isBlank()
            );
            return ResponseEntity.ok(snap);
        } catch (SecurityException ex) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("detail", ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("detail", ex.getMessage()));
        }
    }

    @PostMapping("/benchmarks/run")
    public BenchmarkReport runBenchmarks(@RequestBody(required = false) BenchmarkBody body) {
        int episodes = (body != null && body.episodes() != null) ? body.episodes() : 12;
        episodes = Math.max(3, Math.min(30, episodes));
        return benchmarkService.runBenchmark(episodes);
    }
}
