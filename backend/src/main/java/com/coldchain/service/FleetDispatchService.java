package com.coldchain.service;

import com.coldchain.client.OsrmClient;
import com.coldchain.config.AppProperties;
import com.coldchain.dto.FleetSnapshotDto;
import com.coldchain.dto.IncidentSubmitRequest;
import com.coldchain.dto.ParsedIncident;
import com.coldchain.dto.RerouteSummary;
import com.coldchain.dto.TelemetryPingRequest;
import com.coldchain.model.DeadLetterEvent;
import com.coldchain.model.DeliveryStop;
import com.coldchain.model.FleetState;
import com.coldchain.model.IncidentLog;
import com.coldchain.model.OpsLogEntry;
import com.coldchain.model.StopStatus;
import com.coldchain.model.Truck;
import com.coldchain.model.TruckHealth;
import com.coldchain.repository.DeadLetterRepository;
import com.coldchain.repository.DeliveryStopRepository;
import com.coldchain.repository.FleetStateRepository;
import com.coldchain.repository.IncidentLogRepository;
import com.coldchain.repository.OpsLogRepository;
import com.coldchain.repository.TruckRepository;
import com.coldchain.util.HashUtil;
import com.coldchain.util.SensorSignatureUtil;
import jakarta.annotation.PostConstruct;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Main fleet coordination service.
 * Handles:
 * - Initial shift seeding + OSRM street paths
 * - SHA-256 idempotency deduplication
 * - Driver identity checks + HMAC-signed sensor webhook verification
 * - Optimistic @Version route updates (auto-retries on conflict)
 * - Dead-Letter Queue (DLQ) replay & SSE live dashboard updates
 */
@Service
public class FleetDispatchService {

    public static final double DEPOT_LAT = 13.0285;
    public static final double DEPOT_LNG = 77.5409;

    private final FleetStateRepository stateRepo;
    private final TruckRepository truckRepo;
    private final DeliveryStopRepository stopRepo;
    private final IncidentLogRepository incidentRepo;
    private final DeadLetterRepository dlqRepo;
    private final OpsLogRepository opsLogRepo;
    private final SpoilageCalculator spoilageCalculator;
    private final MessageReaderService messageReader;
    private final RouteOptimizer routeOptimizer;
    private final OsrmClient osrmClient;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    private final List<SseEmitter> sseClients = new CopyOnWriteArrayList<>();

    public FleetDispatchService(
            FleetStateRepository stateRepo,
            TruckRepository truckRepo,
            DeliveryStopRepository stopRepo,
            IncidentLogRepository incidentRepo,
            DeadLetterRepository dlqRepo,
            OpsLogRepository opsLogRepo,
            SpoilageCalculator spoilageCalculator,
            MessageReaderService messageReader,
            RouteOptimizer routeOptimizer,
            OsrmClient osrmClient,
            AppProperties properties,
            ObjectMapper objectMapper,
            TransactionTemplate txTemplate
    ) {
        this.stateRepo = stateRepo;
        this.truckRepo = truckRepo;
        this.stopRepo = stopRepo;
        this.incidentRepo = incidentRepo;
        this.dlqRepo = dlqRepo;
        this.opsLogRepo = opsLogRepo;
        this.spoilageCalculator = spoilageCalculator;
        this.messageReader = messageReader;
        this.routeOptimizer = routeOptimizer;
        this.osrmClient = osrmClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.txTemplate = txTemplate;
    }

    @PostConstruct
    public void ensureSeeded() {
        if (truckRepo.count() == 0) {
            resetShift();
        }
    }

    public synchronized FleetSnapshotDto resetShift() {
        txTemplate.executeWithoutResult(status -> {
            opsLogRepo.deleteAll();
            dlqRepo.deleteAll();
            incidentRepo.deleteAll();
            stopRepo.deleteAll();
            truckRepo.deleteAll();
            stateRepo.deleteAll();

            FleetState state = new FleetState();
            state.setId(1L);
            state.setSimMinute(30.0);
            state.setSimulationRunning(true);
            state.setSpeedMultiplier(1);
            stateRepo.save(state);

            List<Truck> trucks = List.of(
                    new Truck("TRUCK-01", "CryoVan Alpha", "Arjun", "+919800000001", 12.9716, 77.5946, 3.8, 8.0, 140),
                    new Truck("TRUCK-02", "PharmaCold Beta", "Karthik", "+919800000002", 12.9352, 77.6245, 4.1, 8.0, 150),
                    new Truck("TRUCK-03", "BioShield Gamma", "Ramesh", "+919800000003", 12.9982, 77.6380, 4.4, 8.0, 140),
                    new Truck("TRUCK-04", "FreshLine Delta", "Vikram", "+919800000004", 12.9592, 77.6974, 3.6, 7.0, 150),
                    new Truck("TRUCK-05", "Reserve Standby", "Suresh", "+919800000005", 12.9784, 77.6050, 2.9, 8.0, 160)
            );
            truckRepo.saveAll(trucks);

            List<DeliveryStop> stops = List.of(
                    new DeliveryStop("STOP-01", "Manipal Hospital Millers Rd", "mRNA Vaccines", 12.9904, 77.5945, 30, 6200, 8.0, 35, 95, "TRUCK-01", 1, 42.0),
                    new DeliveryStop("STOP-02", "Baptist Hospital Hebbal", "Insulin Vials", 13.0358, 77.5970, 25, 4100, 8.0, 40, 115, "TRUCK-01", 2, 58.0),
                    new DeliveryStop("STOP-03", "Aster CMI Sahakar Nagar", "Blood Plasma", 13.0543, 77.5920, 35, 5300, 6.0, 50, 130, "TRUCK-01", 3, 72.0),

                    new DeliveryStop("STOP-04", "St. John's Medical Koramangala", "Pediatric Vaccines", 12.9296, 77.6203, 35, 5800, 8.0, 35, 90, "TRUCK-02", 1, 41.0),
                    new DeliveryStop("STOP-05", "Apollo Specialty Jayanagar", "Biologics", 12.9255, 77.5938, 30, 4900, 8.0, 45, 105, "TRUCK-02", 2, 56.0),
                    new DeliveryStop("STOP-06", "Fortis Bannerghatta", "Surgical Reagents", 12.8947, 77.5985, 40, 4400, 8.0, 50, 125, "TRUCK-02", 3, 74.0),

                    new DeliveryStop("STOP-07", "Chinmaya Mission Indiranagar", "Insulin Pens", 12.9788, 77.6408, 25, 3600, 8.0, 35, 100, "TRUCK-03", 1, 44.0),
                    new DeliveryStop("STOP-08", "Manipal Old Airport Rd", "Oncology Meds", 12.9585, 77.6488, 35, 7200, 8.0, 45, 110, "TRUCK-03", 2, 59.0),
                    new DeliveryStop("STOP-09", "Sakra World Bellandur", "Cryo Samples", 12.9279, 77.6762, 30, 5100, 8.0, 55, 135, "TRUCK-03", 3, 77.0),

                    new DeliveryStop("STOP-10", "Cloudnine Whitefield", "Neonatal Meds", 12.9810, 77.7280, 25, 4500, 7.0, 40, 110, "TRUCK-04", 1, 49.0),
                    new DeliveryStop("STOP-11", "Vydehi Institute EPIP", "Vaccine Batch B", 12.9765, 77.7165, 35, 5400, 7.0, 50, 125, "TRUCK-04", 2, 62.0),
                    new DeliveryStop("STOP-12", "Spar Hypermarket Marathahalli", "Fresh Dairy", 12.9569, 77.7011, 40, 1450, 6.0, 55, 145, "TRUCK-04", 3, 76.0)
            );
            stopRepo.saveAll(stops);

            recomputeTruckLoadsAndWaypoints(trucks, stops);
            truckRepo.saveAll(trucks);
            addLog("SHIFT_STARTED", "Started Bengaluru cold-chain shift: 5 trucks, 12 medical/dairy stops.");
        });

        FleetSnapshotDto snap = getSnapshot();
        publishSnapshot(snap);
        return snap;
    }

    public FleetSnapshotDto.IncidentView submitIncident(IncidentSubmitRequest req, String headerIdemKey) {
        String rawKey = (req.idempotencyKey() != null && !req.idempotencyKey().isBlank())
                ? req.idempotencyKey().trim()
                : headerIdemKey;

        String idemKey = (rawKey != null && !rawKey.isBlank())
                ? rawKey.trim()
                : HashUtil.sha256Short((req.truckHint() == null ? "" : req.truckHint())
                + "|" + req.message().trim().toLowerCase().replaceAll("\\s+", " "));

        // 1. Idempotency cache check (avoids duplicate AI + solver runs)
        IncidentLog existing = incidentRepo.findByIdempotencyKey(idemKey).orElse(null);
        if (existing != null) {
            txTemplate.executeWithoutResult(status -> {
                FleetState state = stateRepo.findById(1L).orElseThrow();
                state.setIdempotencyHits(state.getIdempotencyHits() + 1);
                stateRepo.save(state);
                addLog("IDEMPOTENCY_HIT", "Duplicate alert skipped via SHA-256 key " + idemKey);
            });
            return toIncidentView(existing, true);
        }

        List<Truck> trucks = truckRepo.findAllByOrderByIdAsc();
        ParsedIncident parsed = messageReader.readDriverMessage(req.message(), trucks, req.truckHint());

        // 2. Driver-to-truck authorization check (if caller includes a registered driverPhone)
        if (req.driverPhone() != null && !req.driverPhone().isBlank() && parsed.truckId() != null) {
            Truck ownedTruck = truckRepo.findByDriverPhone(req.driverPhone().trim()).orElse(null);
            if (ownedTruck == null || !ownedTruck.getId().equals(parsed.truckId())) {
                return quarantineToDlq(idemKey, req.message(), parsed,
                        "Security block: phone " + req.driverPhone() + " is not assigned to " + parsed.truckId());
            }
        }

        // 3. AI confidence & prompt-injection guardrail
        if (parsed.truckId() == null || parsed.confidence() < properties.getMinAiConfidence()) {
            String reason = String.format("Held by safety gate (confidence %.2f < %.2f): %s",
                    parsed.confidence(), properties.getMinAiConfidence(), parsed.reasoning());
            return quarantineToDlq(idemKey, req.message(), parsed, reason);
        }

        // 4. Apply physical fault to target truck
        txTemplate.executeWithoutResult(status -> {
            Truck truck = truckRepo.findById(parsed.truckId()).orElseThrow();
            double nextSlope = Math.max(truck.getTempSlopeCPerMin(), parsed.tempSlopeCPerMin());
            int nextDelay = Math.max(truck.getDelayMinutes(), parsed.extraDelayMin());
            double nextTemp = truck.getCurrentTempC() + (parsed.coolingFailed() ? 0.6 : 0.0);

            truck.setTempSlopeCPerMin(nextSlope);
            truck.setDelayMinutes(nextDelay);
            truck.setCurrentTempC(Math.round(nextTemp * 100.0) / 100.0);
            spoilageCalculator.updateTruckHealth(truck);
            truckRepo.save(truck);

            addLog("FAULT_APPLIED", String.format("%s updated: slope=+%.2fC/m, delay=+%dm (%s)",
                    truck.getId(), nextSlope, nextDelay, parsed.parserMode()));
        });

        // 5. Run VRPTW optimizer with @Version optimistic lock retry loop
        RerouteSummary reroute = runOptimisticReroute("INCIDENT:" + parsed.truckId(), 3, false);
        String finalStatus = reroute.rescuedStopsCount() > 0 ? "REROUTED" : "NO_CHANGE";
        String incId = "INC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String now = Instant.now().toString();

        IncidentLog log = new IncidentLog();
        log.setId(incId);
        log.setIdempotencyKey(idemKey);
        log.setRawMessage(req.message());
        log.setStatus(finalStatus);
        log.setParsedJson(objectMapper.writeValueAsString(parsed));
        log.setRerouteJson(objectMapper.writeValueAsString(reroute));
        log.setCreatedAt(now);
        incidentRepo.save(log);

        publishSnapshot(getSnapshot());
        return toIncidentView(log, false);
    }

    /**
     * Verifies HMAC-SHA256 sensor signature (if provided/enforced) and updates truck telemetry.
     */
    public FleetSnapshotDto processSignedTelemetry(
            TelemetryPingRequest ping,
            String rawPayload,
            String signatureHeader,
            boolean requireSignature
    ) {
        if (requireSignature) {
            boolean valid = SensorSignatureUtil.verifySignature(
                    rawPayload, signatureHeader, properties.getSensorWebhookSecret()
            );
            if (!valid) {
                txTemplate.executeWithoutResult(s ->
                        addLog("SIGNATURE_REJECTED", "Rejected unsigned/forged telemetry ping for " + ping.truckId()));
                throw new SecurityException("Invalid X-Sensor-Signature header");
            }
        }

        TruckHealth updatedHealth = txTemplate.execute(status -> {
            Truck truck = truckRepo.findById(ping.truckId())
                    .orElseThrow(() -> new IllegalArgumentException("Unknown truck: " + ping.truckId()));

            if (ping.lat() != null) truck.setLat(ping.lat());
            if (ping.lng() != null) truck.setLng(ping.lng());
            truck.setCurrentTempC(ping.currentTempC());
            truck.setTempSlopeCPerMin(ping.tempSlopeCPerMin());
            if (ping.delayMinutes() != null) truck.setDelayMinutes(ping.delayMinutes());

            spoilageCalculator.updateTruckHealth(truck);
            truckRepo.save(truck);
            addLog("SENSOR_WEBHOOK", String.format("Verified ping for %s: %.1fC, slope +%.2fC/m (%s)",
                    truck.getId(), truck.getCurrentTempC(), truck.getTempSlopeCPerMin(), truck.getHealth()));
            return truck.getHealth();
        });

        if (updatedHealth != TruckHealth.HEALTHY) {
            runOptimisticReroute("SENSOR:" + ping.truckId(), 3, false);
        }

        FleetSnapshotDto snap = getSnapshot();
        publishSnapshot(snap);
        return snap;
    }

    /**
     * Runs RouteOptimizer outside DB write locks and commits using JPA @Version.
     * If another thread commits a plan change first, we log OPTIMISTIC_LOCK_RETRY and re-solve.
     */
    public RerouteSummary runOptimisticReroute(String reasonTag, int maxAttempts, boolean injectConflictOnce) {
        boolean injected = false;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            FleetState stateSnapshot = stateRepo.findById(1L).orElseThrow();
            List<Truck> trucks = truckRepo.findAllByOrderByIdAsc();
            List<DeliveryStop> stops = stopRepo.findAllByOrderByAssignedTruckIdAscSequenceOrderAscIdAsc();

            long nextVersion = stateSnapshot.getPlanVersion() + 1;
            RouteOptimizer.OptimizeResult result = routeOptimizer.optimize(
                    trucks, stops, stateSnapshot.getSimMinute(), nextVersion
            );

            // Used by concurrency unit test to verify conflict detection + retry recovery
            if (injectConflictOnce && !injected) {
                injected = true;
                txTemplate.executeWithoutResult(status -> {
                    FleetState racer = stateRepo.findById(1L).orElseThrow();
                    racer.setTotalReroutes(racer.getTotalReroutes() + 1);
                    stateRepo.saveAndFlush(racer);
                });
            }

            try {
                RerouteSummary committed = txTemplate.execute(status -> {
                    FleetState current = stateRepo.findById(1L).orElseThrow();
                    if (current.getPlanVersion() != stateSnapshot.getPlanVersion()) {
                        throw new OptimisticLockingFailureException("Version changed while solving");
                    }

                    current.setTotalCargoSavedUsd(
                            current.getTotalCargoSavedUsd() + result.summary().cargoValueSavedUsd()
                    );
                    current.setTotalReroutes(current.getTotalReroutes() + 1);
                    current.setTotalSolveMs(current.getTotalSolveMs() + result.summary().solveLatencyMs());
                    current.setLastRerouteJson(objectMapper.writeValueAsString(result.summary()));
                    FleetState saved = stateRepo.saveAndFlush(current);

                    for (DeliveryStop stop : stops) {
                        RouteOptimizer.StopAssignment assign = result.assignments().get(stop.getId());
                        if (assign != null) {
                            stop.setAssignedTruckId(assign.truckId());
                            stop.setSequenceOrder(assign.sequenceOrder());
                            stop.setEtaMin(assign.etaMin());
                            stop.setStatus(assign.status());
                        }
                    }
                    stopRepo.saveAll(stops);

                    recomputeTruckLoadsAndWaypoints(trucks, stops);
                    truckRepo.saveAll(trucks);

                    addLog("OR_TOOLS_STYLE_REROUTE", "[" + reasonTag + "] v" + saved.getPlanVersion()
                            + " | " + result.summary().notes());
                    return new RerouteSummary(
                            saved.getPlanVersion(),
                            result.summary().solveLatencyMs(),
                            result.summary().rescuedStopsCount(),
                            result.summary().cargoValueSavedUsd(),
                            result.summary().unservedStopsCount(),
                            result.summary().moves(),
                            result.summary().notes()
                    );
                });
                if (committed != null) {
                    return committed;
                }
            } catch (OptimisticLockingFailureException conflict) {
                int currentAttempt = attempt;
                txTemplate.executeWithoutResult(status -> {
                    stateRepo.incrementOptimisticConflicts();
                    addLog("OPTIMISTIC_LOCK_RETRY", "Attempt " + currentAttempt + "/" + maxAttempts
                            + " hit @Version conflict; reloading fresh fleet state.");
                });
                if (attempt == maxAttempts) {
                    throw conflict;
                }
                try {
                    Thread.sleep(5L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        throw new IllegalStateException("Exceeded optimistic lock retries");
    }

    public FleetSnapshotDto.IncidentView replayDlq(
            String dlqId,
            String truckOverride,
            Integer delayMin,
            Boolean coolingFailed
    ) {
        DeadLetterEvent dlq = dlqRepo.findById(dlqId)
                .orElseThrow(() -> new IllegalArgumentException("DLQ event not found: " + dlqId));

        StringBuilder prefix = new StringBuilder();
        if (truckOverride != null && !truckOverride.isBlank()) prefix.append(truckOverride).append(" ");
        if (delayMin != null && delayMin > 0) prefix.append("delayed ").append(delayMin).append(" min ");
        if (Boolean.TRUE.equals(coolingFailed)) prefix.append("cooling unit failed ");

        String fixedMessage = prefix.isEmpty() ? dlq.getRawMessage() : prefix + ": " + dlq.getRawMessage();

        txTemplate.executeWithoutResult(status -> {
            dlq.setReplayed(true);
            dlqRepo.save(dlq);
            addLog("DLQ_REPLAY", "Operator replayed " + dlqId + " with truck=" + truckOverride);
        });

        String freshKey = "replay-" + dlqId + "-" + UUID.randomUUID().toString().substring(0, 6);
        return submitIncident(new IncidentSubmitRequest(fixedMessage, truckOverride, null, freshKey), null);
    }

    public FleetSnapshotDto toggleSimulation(boolean running, Integer speedMultiplier) {
        txTemplate.executeWithoutResult(status -> {
            FleetState state = stateRepo.findById(1L).orElseThrow();
            state.setSimulationRunning(running);
            if (speedMultiplier != null && (speedMultiplier == 1 || speedMultiplier == 2)) {
                state.setSpeedMultiplier(speedMultiplier);
            }
            stateRepo.save(state);
            addLog("SIM_CONTROL", (running ? "Resumed" : "Paused")
                    + " live fleet movement (" + state.getSpeedMultiplier() + "x speed).");
        });
        FleetSnapshotDto snap = getSnapshot();
        publishSnapshot(snap);
        return snap;
    }

    public void recomputeTruckLoadsAndWaypoints(List<Truck> trucks, List<DeliveryStop> stops) {
        for (Truck truck : trucks) {
            int used = 0;
            DeliveryStop nextStop = null;
            List<DeliveryStop> assigned = new ArrayList<>();
            for (DeliveryStop s : stops) {
                if (truck.getId().equals(s.getAssignedTruckId())
                        && (s.getStatus() == StopStatus.PENDING || s.getStatus() == StopStatus.RESCUED)) {
                    used += s.getDemandKg();
                    assigned.add(s);
                }
            }
            truck.setUsedCapacityKg(used);
            assigned.sort(Comparator.comparingInt(DeliveryStop::getSequenceOrder));
            if (!assigned.isEmpty()) {
                nextStop = assigned.get(0);
            }
            if (nextStop != null) {
                List<double[]> streetPts = osrmClient.getStreetRoute(
                        truck.getLat(), truck.getLng(), nextStop.getLat(), nextStop.getLng()
                );
                truck.setRouteWaypointsJson(objectMapper.writeValueAsString(streetPts));
                truck.setWaypointIndex(0);
            } else {
                truck.setRouteWaypointsJson("[]");
                truck.setWaypointIndex(0);
            }
        }
    }

    public FleetSnapshotDto getSnapshot() {
        FleetState state = stateRepo.findById(1L).orElseThrow();
        List<Truck> trucks = truckRepo.findAllByOrderByIdAsc();
        List<DeliveryStop> stops = stopRepo.findAllByOrderByAssignedTruckIdAscSequenceOrderAscIdAsc();
        List<IncidentLog> incidents = incidentRepo.findTop12ByOrderByCreatedAtDesc();
        long dlqOpen = dlqRepo.countByReplayedFalse();

        List<FleetSnapshotDto.TruckView> truckViews = new ArrayList<>();
        for (Truck t : trucks) {
            Double minsLeft = spoilageCalculator.minutesBeforeSpoil(
                    t.getCurrentTempC(), t.getMaxTempC(), t.getTempSlopeCPerMin()
            );
            List<double[]> waypoints = parseWaypoints(t.getRouteWaypointsJson());
            truckViews.add(new FleetSnapshotDto.TruckView(
                    t.getId(), t.getName(), t.getDriverName(), t.getDriverPhone(),
                    t.getLat(), t.getLng(), t.getCurrentTempC(), t.getMaxTempC(),
                    t.getTempSlopeCPerMin(), t.getCapacityKg(), t.getUsedCapacityKg(),
                    t.getDelayMinutes(), t.getHealth(), minsLeft, waypoints
            ));
        }

        List<FleetSnapshotDto.StopView> stopViews = new ArrayList<>();
        double atRiskUsd = 0.0;
        for (DeliveryStop s : stops) {
            stopViews.add(new FleetSnapshotDto.StopView(
                    s.getId(), s.getName(), s.getCargoType(), s.getLat(), s.getLng(),
                    s.getDemandKg(), s.getCargoValueUsd(), s.getMaxTempC(),
                    s.getWindowStartMin(), s.getWindowEndMin(), s.getAssignedTruckId(),
                    s.getSequenceOrder(), s.getEtaMin(), s.getStatus()
            ));
            if ((s.getStatus() == StopStatus.PENDING || s.getStatus() == StopStatus.RESCUED)
                    && s.getAssignedTruckId() != null) {
                for (Truck t : trucks) {
                    if (t.getId().equals(s.getAssignedTruckId()) && t.getHealth() != TruckHealth.HEALTHY) {
                        atRiskUsd += s.getCargoValueUsd();
                    }
                }
            }
        }

        List<FleetSnapshotDto.IncidentView> incidentViews = new ArrayList<>();
        for (IncidentLog log : incidents) {
            incidentViews.add(toIncidentView(log, false));
        }

        double avgSolve = state.getTotalReroutes() > 0
                ? Math.round((state.getTotalSolveMs() / state.getTotalReroutes()) * 100.0) / 100.0
                : 0.0;

        RerouteSummary lastReroute = null;
        if (state.getLastRerouteJson() != null) {
            lastReroute = objectMapper.readValue(state.getLastRerouteJson(), RerouteSummary.class);
        }

        FleetSnapshotDto.OpsMetricsView metrics = new FleetSnapshotDto.OpsMetricsView(
                trucks.size(),
                Math.round(atRiskUsd * 100.0) / 100.0,
                Math.round(state.getTotalCargoSavedUsd() * 100.0) / 100.0,
                state.getTotalReroutes(),
                avgSolve,
                state.getOptimisticConflicts(),
                state.getIdempotencyHits(),
                dlqOpen
        );

        return new FleetSnapshotDto(
                state.getPlanVersion(),
                Math.round(state.getSimMinute() * 10.0) / 10.0,
                state.isSimulationRunning(),
                state.getSpeedMultiplier(),
                DEPOT_LAT,
                DEPOT_LNG,
                truckViews,
                stopViews,
                incidentViews,
                metrics,
                lastReroute
        );
    }

    public List<DeadLetterEvent> listDlq() {
        return dlqRepo.findAllByOrderByCreatedAtDesc();
    }

    public List<OpsLogEntry> listOpsLogs() {
        return opsLogRepo.findTop35ByOrderByIdDesc();
    }

    public SseEmitter registerSseClient() {
        SseEmitter emitter = new SseEmitter(0L);
        sseClients.add(emitter);
        emitter.onCompletion(() -> sseClients.remove(emitter));
        emitter.onTimeout(() -> sseClients.remove(emitter));
        emitter.onError(e -> sseClients.remove(emitter));
        try {
            emitter.send(SseEmitter.event().name("snapshot").data(getSnapshot()));
        } catch (Exception ex) {
            sseClients.remove(emitter);
        }
        return emitter;
    }

    public void publishSnapshot(FleetSnapshotDto snapshot) {
        for (SseEmitter client : sseClients) {
            try {
                client.send(SseEmitter.event().name("snapshot").data(snapshot));
            } catch (Exception ex) {
                sseClients.remove(client);
            }
        }
    }

    public void addLog(String eventType, String detail) {
        opsLogRepo.save(new OpsLogEntry(eventType, detail, Instant.now().toString()));
    }

    private FleetSnapshotDto.IncidentView quarantineToDlq(
            String idemKey,
            String rawMessage,
            ParsedIncident parsed,
            String reason
    ) {
        String incId = "INC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String dlqId = "DLQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String now = Instant.now().toString();

        txTemplate.executeWithoutResult(status -> {
            IncidentLog inc = new IncidentLog();
            inc.setId(incId);
            inc.setIdempotencyKey(idemKey);
            inc.setRawMessage(rawMessage);
            inc.setStatus("SENT_TO_DLQ");
            inc.setParsedJson(objectMapper.writeValueAsString(parsed));
            inc.setCreatedAt(now);
            incidentRepo.save(inc);

            DeadLetterEvent dlq = new DeadLetterEvent();
            dlq.setId(dlqId);
            dlq.setIncidentId(incId);
            dlq.setRawMessage(rawMessage);
            dlq.setReason(reason);
            dlq.setAttempts(3);
            dlq.setReplayed(false);
            dlq.setCreatedAt(now);
            dlqRepo.save(dlq);

            addLog("SENT_TO_DLQ", incId + " -> " + dlqId + ": " + reason);
        });

        publishSnapshot(getSnapshot());
        return new FleetSnapshotDto.IncidentView(
                incId, idemKey, rawMessage, "SENT_TO_DLQ", parsed, null, false, now
        );
    }

    private FleetSnapshotDto.IncidentView toIncidentView(IncidentLog log, boolean cacheHit) {
        ParsedIncident parsed = log.getParsedJson() != null
                ? objectMapper.readValue(log.getParsedJson(), ParsedIncident.class) : null;
        RerouteSummary reroute = log.getRerouteJson() != null
                ? objectMapper.readValue(log.getRerouteJson(), RerouteSummary.class) : null;
        return new FleetSnapshotDto.IncidentView(
                log.getId(), log.getIdempotencyKey(), log.getRawMessage(),
                log.getStatus(), parsed, reroute, cacheHit, log.getCreatedAt()
        );
    }

    private List<double[]> parseWaypoints(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<double[]>>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }
}
