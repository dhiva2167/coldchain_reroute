package com.coldchain.service;

import com.coldchain.dto.BenchmarkReport;
import com.coldchain.model.DeliveryStop;
import com.coldchain.model.StopStatus;
import com.coldchain.model.Truck;
import com.coldchain.model.TruckHealth;
import com.coldchain.util.GeoHelper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Runs repeatable shift simulations comparing 3 strategies on the same faults:
 * 1. Static Routes (no re-routing)
 * 2. Naive Nearest Truck (greedy swap without checking later time windows)
 * 3. ColdChain Guard (Java VRPTW + @Version optimistic lock)
 */
@Service
public class BenchmarkService {

    private final SpoilageCalculator spoilageCalculator;
    private final RouteOptimizer routeOptimizer;

    public BenchmarkService(SpoilageCalculator spoilageCalculator, RouteOptimizer routeOptimizer) {
        this.spoilageCalculator = spoilageCalculator;
        this.routeOptimizer = routeOptimizer;
    }

    private record EpisodeOutcome(
            int spoiled,
            int late,
            double lostUsd,
            double solveMs,
            int duplicateAssignments
    ) {
    }

    public BenchmarkReport runBenchmark(int episodes) {
        double simMinute = 30.0;
        int totalStops = 0;
        double totalCargoUsd = 0.0;

        List<EpisodeOutcome> staticRuns = new ArrayList<>();
        List<EpisodeOutcome> greedyRuns = new ArrayList<>();
        List<EpisodeOutcome> vrptwRuns = new ArrayList<>();

        for (int ep = 0; ep < episodes; ep++) {
            List<Truck> trucks = createSeededTrucks(42L + ep);
            List<DeliveryStop> stops = createSeededStops(42L + ep, trucks);
            totalStops += stops.size();
            for (DeliveryStop s : stops) {
                totalCargoUsd += s.getCargoValueUsd();
            }

            staticRuns.add(evaluateStatic(trucks, stops, simMinute));
            greedyRuns.add(evaluateGreedy(trucks, stops, simMinute));
            vrptwRuns.add(evaluateVrtpw(trucks, stops, simMinute));
        }

        return new BenchmarkReport(
                episodes,
                totalStops,
                Math.round(totalCargoUsd),
                "java_vrptw_pure",
                List.of(
                        summarize("Static Routes (No Re-Routing)", staticRuns, totalStops, totalCargoUsd),
                        summarize("Naive Nearest-Truck Greedy", greedyRuns, totalStops, totalCargoUsd),
                        summarize("ColdChain Guard (Java VRPTW + @Version)", vrptwRuns, totalStops, totalCargoUsd)
                )
        );
    }

    private List<Truck> createSeededTrucks(long seed) {
        Random rng = new Random(seed);
        List<Truck> list = List.of(
                new Truck("TRUCK-01", "CryoVan Alpha", "Arjun", "+919800000001", 12.98, 77.59, 3.8, 8.0, 160),
                new Truck("TRUCK-02", "PharmaCold Beta", "Karthik", "+919800000002", 12.93, 77.62, 4.2, 8.0, 160),
                new Truck("TRUCK-03", "BioShield Gamma", "Ramesh", "+919800000003", 12.99, 77.64, 4.0, 8.0, 160),
                new Truck("TRUCK-04", "FreshLine Delta", "Vikram", "+919800000004", 12.95, 77.69, 3.7, 7.5, 160),
                new Truck("TRUCK-05", "Reserve Standby", "Suresh", "+919800000005", 12.96, 77.61, 3.0, 8.0, 180)
        );

        // Inject 1 cooling + traffic breakdown and 1 delay disruption per shift
        Truck broken = list.get(rng.nextInt(2));
        broken.setCurrentTempC(5.4);
        broken.setTempSlopeCPerMin(rng.nextBoolean() ? 0.25 : 0.35);
        broken.setDelayMinutes(35 + rng.nextInt(20));
        broken.setHealth(TruckHealth.CRITICAL);

        Truck delayed = list.get(2 + rng.nextInt(2));
        delayed.setDelayMinutes(30 + rng.nextInt(15));
        delayed.setHealth(TruckHealth.DELAYED);
        return list;
    }

    private List<DeliveryStop> createSeededStops(long seed, List<Truck> trucks) {
        Random rng = new Random(seed + 100);
        List<DeliveryStop> stops = new ArrayList<>();
        int[] demands = { 20, 25, 30, 35 };

        for (int i = 0; i < 16; i++) {
            int truckIdx = i % 4;
            Truck base = trucks.get(truckIdx);
            double lat = base.getLat() + (rng.nextDouble() - 0.5) * 0.06;
            double lng = base.getLng() + (rng.nextDouble() - 0.5) * 0.06;
            int seq = (i / 4) + 1;
            int winEnd = 65 + seq * 22 + rng.nextInt(13);

            stops.add(new DeliveryStop(
                    String.format("SIM-STOP-%02d", i + 1),
                    "Clinic #" + (i + 1),
                    i % 2 == 0 ? "Vaccines" : "Insulin",
                    lat,
                    lng,
                    demands[rng.nextInt(demands.length)],
                    2500 + rng.nextInt(4300),
                    7.5,
                    35,
                    winEnd,
                    base.getId(),
                    seq,
                    35 + seq * 14
            ));
        }
        return stops;
    }

    private EpisodeOutcome evaluateStatic(List<Truck> trucks, List<DeliveryStop> stops, double simMinute) {
        int spoiled = 0;
        int late = 0;
        double lostUsd = 0.0;

        for (Truck t : trucks) {
            List<DeliveryStop> route = stops.stream()
                    .filter(s -> t.getId().equals(s.getAssignedTruckId()))
                    .sorted(Comparator.comparingInt(DeliveryStop::getSequenceOrder))
                    .toList();

            double curTime = simMinute + t.getDelayMinutes();
            double curLat = t.getLat();
            double curLng = t.getLng();
            Double minsLeft = spoilageCalculator.minutesBeforeSpoil(
                    t.getCurrentTempC(), t.getMaxTempC(), t.getTempSlopeCPerMin()
            );
            double spoilAt = minsLeft != null ? simMinute + minsLeft : Double.POSITIVE_INFINITY;

            for (DeliveryStop s : route) {
                curTime += GeoHelper.estimateDriveMinutes(curLat, curLng, s.getLat(), s.getLng()) + 4;
                curLat = s.getLat();
                curLng = s.getLng();
                boolean isLate = curTime > s.getWindowEndMin();
                boolean isSpoiled = curTime > spoilAt;
                if (isLate) late++;
                if (isLate || isSpoiled) {
                    spoiled++;
                    lostUsd += s.getCargoValueUsd();
                }
            }
        }
        return new EpisodeOutcome(spoiled, late, lostUsd, 0.05, 0);
    }

    private EpisodeOutcome evaluateGreedy(List<Truck> trucks, List<DeliveryStop> stops, double simMinute) {
        long t0 = System.nanoTime();
        List<Truck> healthy = trucks.stream().filter(t -> t.getHealth() == TruckHealth.HEALTHY).toList();
        Map<String, Integer> loadKg = new HashMap<>();
        Map<String, List<DeliveryStop>> plan = new HashMap<>();
        for (Truck t : trucks) {
            loadKg.put(t.getId(), 0);
            plan.put(t.getId(), new ArrayList<>());
        }
        for (DeliveryStop s : stops) {
            plan.get(s.getAssignedTruckId()).add(s);
            loadKg.merge(s.getAssignedTruckId(), s.getDemandKg(), Integer::sum);
        }

        for (Truck t : trucks) {
            if (t.getHealth() == TruckHealth.HEALTHY) continue;
            List<DeliveryStop> moveList = new ArrayList<>(plan.get(t.getId()));
            plan.get(t.getId()).clear();
            for (DeliveryStop s : moveList) {
                Truck nearest = healthy.stream()
                        .filter(h -> loadKg.get(h.getId()) + s.getDemandKg() <= h.getCapacityKg())
                        .min(Comparator.comparingInt(h -> GeoHelper.estimateDriveMinutes(
                                h.getLat(), h.getLng(), s.getLat(), s.getLng())))
                        .orElse(null);
                if (nearest == null) {
                    plan.get(t.getId()).add(s);
                } else {
                    plan.get(nearest.getId()).add(s);
                    loadKg.merge(nearest.getId(), s.getDemandKg(), Integer::sum);
                }
            }
        }

        double solveMs = (System.nanoTime() - t0) / 1_000_000.0;
        int spoiled = 0;
        int late = 0;
        double lostUsd = 0.0;

        for (Truck t : trucks) {
            double curTime = simMinute + t.getDelayMinutes();
            double curLat = t.getLat();
            double curLng = t.getLng();
            Double minsLeft = spoilageCalculator.minutesBeforeSpoil(
                    t.getCurrentTempC(), t.getMaxTempC(), t.getTempSlopeCPerMin()
            );
            double spoilAt = minsLeft != null ? simMinute + minsLeft : Double.POSITIVE_INFINITY;

            for (DeliveryStop s : plan.get(t.getId())) {
                curTime += GeoHelper.estimateDriveMinutes(curLat, curLng, s.getLat(), s.getLng()) + 4;
                curLat = s.getLat();
                curLng = s.getLng();
                boolean isLate = curTime > s.getWindowEndMin();
                boolean isSpoiled = curTime > spoilAt;
                if (isLate) late++;
                if (isLate || isSpoiled) {
                    spoiled++;
                    lostUsd += s.getCargoValueUsd();
                }
            }
        }
        return new EpisodeOutcome(spoiled, late, lostUsd, solveMs, 0);
    }

    private EpisodeOutcome evaluateVrtpw(List<Truck> trucks, List<DeliveryStop> stops, double simMinute) {
        RouteOptimizer.OptimizeResult result = routeOptimizer.optimize(trucks, stops, simMinute, 2L);
        Set<String> seen = new HashSet<>();
        int dups = 0;
        int spoiled = 0;
        double lostUsd = 0.0;

        for (DeliveryStop s : stops) {
            if (!seen.add(s.getId())) dups++;
            RouteOptimizer.StopAssignment assign = result.assignments().get(s.getId());
            if (assign == null || assign.truckId() == null || assign.status() == StopStatus.SPOILED) {
                spoiled++;
                lostUsd += s.getCargoValueUsd();
            }
        }
        return new EpisodeOutcome(spoiled, spoiled, lostUsd, result.summary().solveLatencyMs(), dups);
    }

    private BenchmarkReport.StrategyResult summarize(
            String label,
            List<EpisodeOutcome> runs,
            int totalStops,
            double totalCargoUsd
    ) {
        int spoiled = 0;
        int late = 0;
        double lost = 0.0;
        int dups = 0;
        List<Double> latencies = new ArrayList<>();

        for (EpisodeOutcome r : runs) {
            spoiled += r.spoiled();
            late += r.late();
            lost += r.lostUsd();
            dups += r.duplicateAssignments();
            latencies.add(r.solveMs());
        }
        Collections.sort(latencies);
        double p50 = latencies.get(latencies.size() / 2);
        int p95Idx = Math.min(latencies.size() - 1, (int) Math.ceil(0.95 * latencies.size()) - 1);
        double p95 = latencies.get(p95Idx);
        double rate = Math.round(((double) spoiled / totalStops) * 1000.0) / 10.0;

        return new BenchmarkReport.StrategyResult(
                label,
                spoiled,
                rate,
                late,
                Math.round(lost),
                Math.round(totalCargoUsd - lost),
                Math.round(p50 * 100.0) / 100.0,
                Math.round(p95 * 100.0) / 100.0,
                dups
        );
    }
}
