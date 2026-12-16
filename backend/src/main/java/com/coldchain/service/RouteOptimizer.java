package com.coldchain.service;

import com.coldchain.dto.RerouteSummary;
import com.coldchain.model.DeliveryStop;
import com.coldchain.model.StopStatus;
import com.coldchain.model.Truck;
import com.coldchain.util.GeoHelper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java Vehicle Routing Problem with Time Windows (VRPTW) solver.
 *
 * Written with simple loops and helper methods so it is easy to read and explain:
 * 1. Keep stops that are still safe on their current trucks.
 * 2. Take stops from failing or delayed trucks and rescue high-value cargo first.
 * 3. Only move a stop to a truck that passes ALL 3 checks:
 *    - enough spare weight capacity (kg)
 *    - arrives before the customer's deadline (windowEndMin)
 *    - arrives before the truck's cooling breaks down (minutesBeforeSpoil)
 */
@Component
public class RouteOptimizer {

    private static final int UNLOAD_MINUTES_PER_STOP = 4;
    private static final int SWAP_TRUCK_PENALTY = 4;

    private final SpoilageCalculator spoilageCalculator;

    public RouteOptimizer(SpoilageCalculator spoilageCalculator) {
        this.spoilageCalculator = spoilageCalculator;
    }

    public record StopAssignment(String truckId, int sequenceOrder, double etaMin, StopStatus status) {
    }

    public record OptimizeResult(Map<String, StopAssignment> assignments, RerouteSummary summary) {
    }

    private record RouteCheck(boolean valid, double cost, List<Double> etas) {
    }

    public OptimizeResult optimize(
            List<Truck> trucks,
            List<DeliveryStop> allStops,
            double simMinute,
            long nextPlanVersion
    ) {
        long startNs = System.nanoTime();

        List<DeliveryStop> activeStops = new ArrayList<>();
        for (DeliveryStop s : allStops) {
            if (s.getStatus() == StopStatus.PENDING || s.getStatus() == StopStatus.RESCUED) {
                activeStops.add(s);
            }
        }

        if (activeStops.isEmpty() || trucks.isEmpty()) {
            double ms = elapsedMs(startNs);
            RerouteSummary empty = new RerouteSummary(
                    nextPlanVersion, ms, 0, 0.0, 0, List.of(),
                    "No pending stops need re-routing."
            );
            return new OptimizeResult(Map.of(), empty);
        }

        Map<String, Truck> truckById = new HashMap<>();
        Map<String, List<DeliveryStop>> routes = new LinkedHashMap<>();
        for (Truck t : trucks) {
            truckById.put(t.getId(), t);
            routes.put(t.getId(), new ArrayList<>());
        }

        // Step 1: Keep stops whose current truck can still safely deliver them on time.
        List<DeliveryStop> displaced = new ArrayList<>();
        for (Truck t : trucks) {
            List<DeliveryStop> currentStops = new ArrayList<>();
            for (DeliveryStop s : activeStops) {
                if (t.getId().equals(s.getAssignedTruckId())) {
                    currentStops.add(s);
                }
            }
            currentStops.sort(Comparator.comparingInt(DeliveryStop::getSequenceOrder)
                    .thenComparingInt(DeliveryStop::getWindowEndMin));

            for (DeliveryStop s : currentStops) {
                List<DeliveryStop> candidate = new ArrayList<>(routes.get(t.getId()));
                candidate.add(s);
                if (checkRoute(t, candidate, simMinute).valid()) {
                    routes.put(t.getId(), candidate);
                } else {
                    displaced.add(s);
                }
            }
        }

        for (DeliveryStop s : activeStops) {
            if (s.getAssignedTruckId() == null || !truckById.containsKey(s.getAssignedTruckId())) {
                displaced.add(s);
            }
        }

        // Step 2: Rescue highest-value cargo (vaccines/biologics) and earliest deadlines first.
        displaced.sort((a, b) -> {
            int valCmp = Double.compare(b.getCargoValueUsd(), a.getCargoValueUsd());
            return valCmp != 0 ? valCmp : Integer.compare(a.getWindowEndMin(), b.getWindowEndMin());
        });

        for (DeliveryStop stop : displaced) {
            String bestTruckId = null;
            int bestPosition = 0;
            double bestCostIncrease = Double.MAX_VALUE;

            for (Truck truck : trucks) {
                List<DeliveryStop> existingRoute = routes.get(truck.getId());
                RouteCheck before = checkRoute(truck, existingRoute, simMinute);
                double baseCost = before.valid() ? before.cost() : 0.0;

                for (int pos = 0; pos <= existingRoute.size(); pos++) {
                    List<DeliveryStop> trial = new ArrayList<>(existingRoute);
                    trial.add(pos, stop);

                    RouteCheck after = checkRoute(truck, trial, simMinute);
                    if (after.valid()) {
                        double increase = after.cost() - baseCost;
                        if (increase < bestCostIncrease) {
                            bestCostIncrease = increase;
                            bestTruckId = truck.getId();
                            bestPosition = pos;
                        }
                    }
                }
            }

            if (bestTruckId != null) {
                routes.get(bestTruckId).add(bestPosition, stop);
            }
        }

        // Step 3: Light local-search cleanup (swap stop orders inside a truck if faster).
        for (Truck truck : trucks) {
            List<DeliveryStop> seq = routes.get(truck.getId());
            double bestCost = checkRoute(truck, seq, simMinute).cost();
            for (int i = 0; i < seq.size(); i++) {
                for (int j = i + 1; j < seq.size(); j++) {
                    List<DeliveryStop> swapped = new ArrayList<>(seq);
                    DeliveryStop tmp = swapped.get(i);
                    swapped.set(i, swapped.get(j));
                    swapped.set(j, tmp);
                    RouteCheck check = checkRoute(truck, swapped, simMinute);
                    if (check.valid() && check.cost() < bestCost - 0.01) {
                        seq = swapped;
                        bestCost = check.cost();
                    }
                }
            }
            routes.put(truck.getId(), seq);
        }

        // Step 4: Build final assignments and rescue explanations.
        Map<String, StopAssignment> finalAssignments = new LinkedHashMap<>();
        List<RerouteSummary.StopMove> moves = new ArrayList<>();
        double cargoSavedUsd = 0.0;

        for (Truck truck : trucks) {
            List<DeliveryStop> seq = routes.get(truck.getId());
            RouteCheck check = checkRoute(truck, seq, simMinute);
            for (int i = 0; i < seq.size(); i++) {
                DeliveryStop stop = seq.get(i);
                double eta = check.etas().get(i);
                String oldTruckId = stop.getAssignedTruckId();
                boolean moved = oldTruckId != null && !oldTruckId.equals(truck.getId());
                StopStatus nextStatus = moved ? StopStatus.RESCUED : StopStatus.PENDING;

                finalAssignments.put(stop.getId(), new StopAssignment(truck.getId(), i + 1, eta, nextStatus));

                if (moved) {
                    cargoSavedUsd += stop.getCargoValueUsd();
                    Truck oldTruck = truckById.get(oldTruckId);
                    moves.add(new RerouteSummary.StopMove(
                            stop.getId(),
                            stop.getName(),
                            stop.getCargoType(),
                            stop.getCargoValueUsd(),
                            oldTruckId,
                            truck.getId(),
                            buildMoveReason(oldTruck, truck, eta, stop)
                    ));
                }
            }
        }

        int unservedCount = 0;
        for (DeliveryStop stop : activeStops) {
            if (!finalAssignments.containsKey(stop.getId())) {
                unservedCount++;
                finalAssignments.put(stop.getId(), new StopAssignment(null, 0, 0.0, StopStatus.SPOILED));
            }
        }

        double ms = elapsedMs(startNs);
        String notes = moves.isEmpty()
                ? String.format("All routes stay optimal (%.2f ms).", ms)
                : String.format("Rescued %d stop(s) worth $%,.0f in %.2f ms.", moves.size(), cargoSavedUsd, ms);

        RerouteSummary summary = new RerouteSummary(
                nextPlanVersion,
                ms,
                moves.size(),
                Math.round(cargoSavedUsd * 100.0) / 100.0,
                unservedCount,
                moves,
                notes
        );
        return new OptimizeResult(finalAssignments, summary);
    }

    private RouteCheck checkRoute(Truck truck, List<DeliveryStop> seq, double simMinute) {
        int totalKg = 0;
        for (DeliveryStop s : seq) {
            totalKg += s.getDemandKg();
        }
        if (totalKg > truck.getCapacityKg()) {
            return new RouteCheck(false, Double.MAX_VALUE, List.of());
        }

        double startMinute = simMinute + Math.max(0, truck.getDelayMinutes());
        Double minutesBeforeSpoil = spoilageCalculator.minutesBeforeSpoil(
                truck.getCurrentTempC(), truck.getMaxTempC(), truck.getTempSlopeCPerMin()
        );
        double spoilDeadline = minutesBeforeSpoil != null
                ? simMinute + minutesBeforeSpoil
                : Double.POSITIVE_INFINITY;

        if (spoilDeadline < startMinute && !seq.isEmpty()) {
            return new RouteCheck(false, Double.MAX_VALUE, List.of());
        }

        double currentTime = startMinute;
        double curLat = truck.getLat();
        double curLng = truck.getLng();
        double penalty = 0.0;
        List<Double> etas = new ArrayList<>();

        for (DeliveryStop stop : seq) {
            int driveMin = GeoHelper.estimateDriveMinutes(curLat, curLng, stop.getLat(), stop.getLng());
            double arrive = currentTime + driveMin;
            double serviceStart = Math.max(arrive, stop.getWindowStartMin());

            if (serviceStart > stop.getWindowEndMin() || serviceStart > spoilDeadline) {
                return new RouteCheck(false, Double.MAX_VALUE, List.of());
            }

            etas.add(Math.round(serviceStart * 10.0) / 10.0);
            if (stop.getAssignedTruckId() != null && !stop.getAssignedTruckId().equals(truck.getId())) {
                penalty += SWAP_TRUCK_PENALTY;
            }
            currentTime = serviceStart + UNLOAD_MINUTES_PER_STOP;
            curLat = stop.getLat();
            curLng = stop.getLng();
        }

        double totalCost = (currentTime - startMinute) + penalty;
        return new RouteCheck(true, totalCost, etas);
    }

    private String buildMoveReason(Truck oldTruck, Truck newTruck, double eta, DeliveryStop stop) {
        if (oldTruck == null) {
            return "Assigned to " + newTruck.getId() + " (ETA t+" + Math.round(eta) + "m).";
        }
        List<String> causes = new ArrayList<>();
        if (oldTruck.getTempSlopeCPerMin() > 0.01) {
            Double minsLeft = spoilageCalculator.minutesBeforeSpoil(
                    oldTruck.getCurrentTempC(), oldTruck.getMaxTempC(), oldTruck.getTempSlopeCPerMin()
            );
            causes.add(oldTruck.getId() + " cooling failing (" + minsLeft + "m left)");
        }
        if (oldTruck.getDelayMinutes() > 0) {
            causes.add(oldTruck.getId() + " delayed +" + oldTruck.getDelayMinutes() + "m");
        }
        String why = causes.isEmpty() ? oldTruck.getId() + " overloaded" : String.join(" & ", causes);
        return why + "; moved to " + newTruck.getId() + " (ETA t+" + Math.round(eta) + "m <= window t+"
                + stop.getWindowEndMin() + "m).";
    }

    private double elapsedMs(long startNs) {
        return Math.round(((System.nanoTime() - startNs) / 1_000_000.0) * 100.0) / 100.0;
    }
}
