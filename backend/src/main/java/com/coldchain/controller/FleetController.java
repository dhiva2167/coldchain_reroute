package com.coldchain.controller;

import com.coldchain.config.AppProperties;
import com.coldchain.dto.FleetSnapshotDto;
import com.coldchain.service.FleetDispatchService;
import com.coldchain.service.FleetSimulator;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class FleetController {

    private final FleetDispatchService dispatchService;
    private final FleetSimulator simulator;
    private final AppProperties properties;

    public FleetController(
            FleetDispatchService dispatchService,
            FleetSimulator simulator,
            AppProperties properties
    ) {
        this.dispatchService = dispatchService;
        this.simulator = simulator;
        this.properties = properties;
    }

    public record SimulationControlBody(boolean running, Integer speedMultiplier) {
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of(
                "status", "ok",
                "llmConfigured", properties.hasLlmKey(),
                "llmModel", properties.hasLlmKey() ? properties.getLlmModel() : "java_rule_reader",
                "solverEngine", "java_vrptw_pure"
        );
    }

    @GetMapping("/fleet")
    public FleetSnapshotDto getFleet() {
        return dispatchService.getSnapshot();
    }

    @PostMapping("/fleet/reset")
    public FleetSnapshotDto resetShift() {
        return dispatchService.resetShift();
    }

    @PostMapping("/fleet/simulation")
    public FleetSnapshotDto controlSimulation(@RequestBody SimulationControlBody body) {
        return dispatchService.toggleSimulation(body.running(), body.speedMultiplier());
    }

    @PostMapping("/fleet/simulate-breakdown")
    public FleetSnapshotDto simulateBreakdown() {
        return simulator.triggerDemoBreakdown();
    }

    @GetMapping("/stream/fleet")
    public SseEmitter streamFleet() {
        return dispatchService.registerSseClient();
    }
}
