package com.coldchain.service;

import com.coldchain.client.OsrmClient;
import com.coldchain.config.AppProperties;
import com.coldchain.dto.FleetSnapshotDto;
import com.coldchain.dto.IncidentSubmitRequest;
import com.coldchain.dto.TelemetryPingRequest;
import com.coldchain.model.DeliveryStop;
import com.coldchain.model.FleetState;
import com.coldchain.model.StopStatus;
import com.coldchain.model.Truck;
import com.coldchain.model.TruckHealth;
import com.coldchain.repository.DeliveryStopRepository;
import com.coldchain.repository.FleetStateRepository;
import com.coldchain.repository.TruckRepository;
import com.coldchain.util.SensorSignatureUtil;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Digital Twin Background Simulator.
 *
 * Runs automatically every 1.5 seconds (no manual "Step +5m" button needed):
 * 1. Moves each truck along real OpenStreetMap street waypoints toward its next stop.
 * 2. Simulates natural cargo temperature fluctuations + brief door-open warming when unloading.
 * 3. Completes deliveries automatically on arrival and fetches the next street path.
 * 4. Sends HMAC-SHA256 signed sensor webhooks when cooling breaks, just like real IoT hardware.
 */
@Component
public class FleetSimulator {

    private final FleetStateRepository stateRepo;
    private final TruckRepository truckRepo;
    private final DeliveryStopRepository stopRepo;
    private final SpoilageCalculator spoilageCalculator;
    private final FleetDispatchService dispatchService;
    private final OsrmClient osrmClient;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    private final Random random = new Random();

    public FleetSimulator(
            FleetStateRepository stateRepo,
            TruckRepository truckRepo,
            DeliveryStopRepository stopRepo,
            SpoilageCalculator spoilageCalculator,
            FleetDispatchService dispatchService,
            OsrmClient osrmClient,
            AppProperties properties,
            ObjectMapper objectMapper,
            TransactionTemplate txTemplate
    ) {
        this.stateRepo = stateRepo;
        this.truckRepo = truckRepo;
        this.stopRepo = stopRepo;
        this.spoilageCalculator = spoilageCalculator;
        this.dispatchService = dispatchService;
        this.osrmClient = osrmClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.txTemplate = txTemplate;
    }

    @Scheduled(fixedDelay = 1500)
    public void tickLiveFleet() {
        FleetState state = stateRepo.findById(1L).orElse(null);
        if (state == null || !state.isSimulationRunning()) {
            return;
        }

        double simMinutesPerTick = 0.5 * state.getSpeedMultiplier();
        boolean needAutoReroute = false;

        Boolean rerouteNeeded = txTemplate.execute(status -> {
            FleetState current = stateRepo.findById(1L).orElseThrow();
            double nextMinute = current.getSimMinute() + simMinutesPerTick;
            current.setSimMinute(Math.round(nextMinute * 10.0) / 10.0);
            stateRepo.save(current);

            List<Truck> trucks = truckRepo.findAllByOrderByIdAsc();
            List<DeliveryStop> stops = stopRepo.findAllByOrderByAssignedTruckIdAscSequenceOrderAscIdAsc();
            boolean shouldReroute = false;

            for (Truck truck : trucks) {
                List<DeliveryStop> route = stops.stream()
                        .filter(s -> truck.getId().equals(s.getAssignedTruckId())
                                && (s.getStatus() == StopStatus.PENDING || s.getStatus() == StopStatus.RESCUED))
                        .sorted(Comparator.comparingInt(DeliveryStop::getSequenceOrder))
                        .toList();

                // If unloading at a stop (door open), warm slightly for 2 ticks before driving again
                if (truck.getDoorOpenTicks() > 0) {
                    truck.setDoorOpenTicks(truck.getDoorOpenTicks() - 1);
                    truck.setCurrentTempC(round2(truck.getCurrentTempC() + 0.14));
                } else if (truck.getTempSlopeCPerMin() > 0.01) {
                    // Broken compressor: temperature rises continuously
                    truck.setCurrentTempC(round2(truck.getCurrentTempC() + truck.getTempSlopeCPerMin() * simMinutesPerTick));
                } else {
                    // Normal working refrigeration: natural ±0.08C hum around 3.6C
                    double jitter = (random.nextDouble() - 0.5) * 0.14;
                    double pullTowardTarget = (3.7 - truck.getCurrentTempC()) * 0.12;
                    truck.setCurrentTempC(round2(Math.max(2.0, truck.getCurrentTempC() + pullTowardTarget + jitter)));
                }

                // Traffic delay slowly clears over time
                if (truck.getDelayMinutes() > 0) {
                    truck.setDelayMinutes(Math.max(0, truck.getDelayMinutes() - (int) Math.ceil(simMinutesPerTick)));
                }

                if (!route.isEmpty() && truck.getDoorOpenTicks() == 0) {
                    List<double[]> waypoints = parseWaypoints(truck.getRouteWaypointsJson());
                    if (!waypoints.isEmpty()) {
                        // Delayed trucks crawl slowly; healthy trucks advance 1-2 street waypoints per tick
                        int step = truck.getDelayMinutes() > 15 ? 0 : Math.max(1, current.getSpeedMultiplier());
                        int nextIdx = Math.min(waypoints.size() - 1, truck.getWaypointIndex() + step);
                        double[] pos = waypoints.get(nextIdx);
                        truck.setLat(pos[0]);
                        truck.setLng(pos[1]);
                        truck.setWaypointIndex(nextIdx);

                        // Arrived at current stop!
                        if (nextIdx >= waypoints.size() - 1) {
                            DeliveryStop arrived = route.get(0);
                            boolean spoiled = truck.getCurrentTempC() > arrived.getMaxTempC();
                            arrived.setStatus(spoiled ? StopStatus.SPOILED : StopStatus.DELIVERED);
                            stopRepo.save(arrived);

                            truck.setDoorOpenTicks(2);
                            dispatchService.addLog(
                                    spoiled ? "CARGO_SPOILED" : "DELIVERED",
                                    arrived.getId() + " (" + arrived.getName() + ") -> " + arrived.getStatus()
                                            + " by " + truck.getId() + " at " + truck.getCurrentTempC() + "C"
                            );

                            // Load street waypoints to the following stop if one remains
                            if (route.size() > 1) {
                                DeliveryStop nextStop = route.get(1);
                                List<double[]> nextPts = osrmClient.getStreetRoute(
                                        truck.getLat(), truck.getLng(), nextStop.getLat(), nextStop.getLng()
                                );
                                truck.setRouteWaypointsJson(objectMapper.writeValueAsString(nextPts));
                                truck.setWaypointIndex(0);
                            } else {
                                truck.setRouteWaypointsJson("[]");
                                truck.setWaypointIndex(0);
                            }
                        }
                    }
                }

                spoilageCalculator.updateTruckHealth(truck);
                if (truck.getHealth() == TruckHealth.CRITICAL) {
                    shouldReroute = true;
                }
            }

            // Recompute active weight carried
            for (Truck truck : trucks) {
                int used = 0;
                for (DeliveryStop s : stops) {
                    if (truck.getId().equals(s.getAssignedTruckId())
                            && (s.getStatus() == StopStatus.PENDING || s.getStatus() == StopStatus.RESCUED)) {
                        used += s.getDemandKg();
                    }
                }
                truck.setUsedCapacityKg(used);
            }
            truckRepo.saveAll(trucks);
            return shouldReroute;
        });

        needAutoReroute = Boolean.TRUE.equals(rerouteNeeded);
        if (needAutoReroute) {
            // Check if any active stops remain on CRITICAL trucks before re-solving
            List<DeliveryStop> stopsNow = stopRepo.findAllByOrderByAssignedTruckIdAscSequenceOrderAscIdAsc();
            List<Truck> trucksNow = truckRepo.findAllByOrderByIdAsc();
            boolean hasAtRiskStops = stopsNow.stream().anyMatch(s ->
                    (s.getStatus() == StopStatus.PENDING || s.getStatus() == StopStatus.RESCUED)
                            && trucksNow.stream().anyMatch(t ->
                            t.getId().equals(s.getAssignedTruckId()) && t.getHealth() == TruckHealth.CRITICAL));
            if (hasAtRiskStops) {
                dispatchService.runOptimisticReroute("AUTO_THERMAL_GUARD", 3, false);
            }
        }

        dispatchService.publishSnapshot(dispatchService.getSnapshot());
    }

    /**
     * Triggered by the single "Simulate Breakdown" button in the UI during a demo:
     * Sends a genuine HMAC-SHA256 signed IoT sensor fault on a healthy active truck.
     */
    public FleetSnapshotDto triggerDemoBreakdown() {
        List<Truck> trucks = truckRepo.findAllByOrderByIdAsc();
        List<DeliveryStop> stops = stopRepo.findAllByOrderByAssignedTruckIdAscSequenceOrderAscIdAsc();

        Truck target = trucks.stream()
                .filter(t -> t.getHealth() == TruckHealth.HEALTHY
                        && stops.stream().anyMatch(s -> t.getId().equals(s.getAssignedTruckId())
                        && s.getStatus() == StopStatus.PENDING))
                .findFirst()
                .orElse(trucks.get(1));

        TelemetryPingRequest ping = new TelemetryPingRequest(
                target.getId(),
                null,
                null,
                5.9,
                0.35,
                40
        );
        String payloadJson = objectMapper.writeValueAsString(ping);
        String sig = SensorSignatureUtil.signPayload(payloadJson, properties.getSensorWebhookSecret());
        return dispatchService.processSignedTelemetry(ping, payloadJson, sig, true);
    }

    private List<double[]> parseWaypoints(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<double[]>>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
