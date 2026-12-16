package com.coldchain.controller;

import com.coldchain.dto.FleetSnapshotDto;
import com.coldchain.model.DeadLetterEvent;
import com.coldchain.model.OpsLogEntry;
import com.coldchain.service.FleetDispatchService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/ops")
public class OpsController {

    private final FleetDispatchService dispatchService;

    public OpsController(FleetDispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    public record DlqReplayBody(String truckOverride, Integer overrideDelayMin, Boolean overrideCoolingFailed) {
    }

    @GetMapping("/dlq")
    public List<DeadLetterEvent> getDlq() {
        return dispatchService.listDlq();
    }

    @PostMapping("/dlq/{dlqId}/replay")
    public ResponseEntity<?> replayDlq(
            @PathVariable String dlqId,
            @RequestBody(required = false) DlqReplayBody body
    ) {
        try {
            FleetSnapshotDto.IncidentView view = dispatchService.replayDlq(
                    dlqId,
                    body != null ? body.truckOverride() : null,
                    body != null ? body.overrideDelayMin() : null,
                    body != null ? body.overrideCoolingFailed() : null
            );
            return ResponseEntity.ok(view);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("detail", ex.getMessage()));
        }
    }

    @GetMapping("/logs")
    public List<OpsLogEntry> getLogs() {
        return dispatchService.listOpsLogs();
    }
}
