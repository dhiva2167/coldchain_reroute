package com.coldchain;

import com.coldchain.config.AppProperties;
import com.coldchain.dto.BenchmarkReport;
import com.coldchain.dto.FleetSnapshotDto;
import com.coldchain.dto.IncidentSubmitRequest;
import com.coldchain.dto.RerouteSummary;
import com.coldchain.dto.TelemetryPingRequest;
import com.coldchain.model.DeadLetterEvent;
import com.coldchain.model.StopStatus;
import com.coldchain.service.BenchmarkService;
import com.coldchain.service.FleetDispatchService;
import com.coldchain.util.SensorSignatureUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class DispatchConcurrencyAndApiTest {

    @Autowired
    private FleetDispatchService dispatchService;

    @Autowired
    private BenchmarkService benchmarkService;

    @Autowired
    private AppProperties properties;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        dispatchService.resetShift();
    }

    @Test
    void rescueAndIdempotencyCacheWorkCleanly() {
        FleetSnapshotDto.IncidentView first = dispatchService.submitIncident(
                new IncidentSubmitRequest(
                        "Compressor died on TRUCK-02 near Silk Board, 45 min jam!",
                        "TRUCK-02",
                        null,
                        null
                ),
                null
        );
        assertEquals("REROUTED", first.status());
        assertFalse(first.cacheHit());
        assertNotNull(first.reroute());
        assertTrue(first.reroute().rescuedStopsCount() >= 1);
        assertTrue(first.reroute().cargoValueSavedUsd() > 0);

        FleetSnapshotDto snap = dispatchService.getSnapshot();
        assertTrue(snap.stops().stream().anyMatch(s -> s.status() == StopStatus.RESCUED));

        FleetSnapshotDto.IncidentView second = dispatchService.submitIncident(
                new IncidentSubmitRequest(
                        "Compressor died on TRUCK-02 near Silk Board, 45 min jam!",
                        "TRUCK-02",
                        null,
                        null
                ),
                null
        );
        assertTrue(second.cacheHit());
        assertEquals(first.id(), second.id());
        assertEquals(1, dispatchService.getSnapshot().opsMetrics().idempotencyHits());
    }

    @Test
    void driverPhoneCannotTamperWithAnotherTruckAndBadHmacIsRejected() {
        // Driver Arjun (+919800000001) owns TRUCK-01, NOT TRUCK-02
        FleetSnapshotDto.IncidentView blocked = dispatchService.submitIncident(
                new IncidentSubmitRequest(
                        "TRUCK-02 cooling failed, 45 min delay",
                        "TRUCK-02",
                        "+919800000001",
                        null
                ),
                null
        );
        assertEquals("SENT_TO_DLQ", blocked.status());

        TelemetryPingRequest ping = new TelemetryPingRequest("TRUCK-02", null, null, 6.0, 0.35, 35);
        String body = objectMapper.writeValueAsString(ping);
        assertThrows(SecurityException.class,
                () -> dispatchService.processSignedTelemetry(ping, body, "forged-sig", true));

        String validSig = SensorSignatureUtil.signPayload(body, properties.getSensorWebhookSecret());
        FleetSnapshotDto updated = dispatchService.processSignedTelemetry(ping, body, validSig, true);
        assertTrue(updated.opsMetrics().totalCargoSavedUsd() > 0);
    }

    @Test
    void optimisticLockConflictRecoversAndConcurrentBurstDropsZeroStops() throws Exception {
        RerouteSummary recovered = dispatchService.runOptimisticReroute("CONFLICT_TEST", 3, true);
        FleetSnapshotDto afterConflict = dispatchService.getSnapshot();
        assertTrue(afterConflict.opsMetrics().optimisticConflicts() >= 1);
        assertEquals(recovered.planVersion(), afterConflict.planVersion());

        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Callable<RerouteSummary>> tasks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            final int idx = i;
            tasks.add(() -> dispatchService.runOptimisticReroute("BURST-" + idx, 12, false));
        }
        List<Future<RerouteSummary>> futures = pool.invokeAll(tasks);
        pool.shutdown();

        for (Future<RerouteSummary> f : futures) {
            assertNotNull(f.get());
        }

        FleetSnapshotDto snap = dispatchService.getSnapshot();
        assertEquals(12, snap.stops().size());
        Set<String> uniqueIds = new HashSet<>();
        for (FleetSnapshotDto.StopView s : snap.stops()) {
            uniqueIds.add(s.id());
        }
        assertEquals(12, uniqueIds.size());
        for (FleetSnapshotDto.TruckView t : snap.trucks()) {
            assertTrue(t.usedCapacityKg() <= t.capacityKg());
        }
    }

    @Test
    void lowConfidenceMessageGoesToDlqAndReplaysCleanly() {
        FleetSnapshotDto.IncidentView low = dispatchService.submitIncident(
                new IncidentSubmitRequest("weird rattling noise somewhere maybe check", null, null, null),
                null
        );
        assertEquals("SENT_TO_DLQ", low.status());

        List<DeadLetterEvent> dlq = dispatchService.listDlq();
        assertEquals(1, dlq.size());
        assertFalse(dlq.get(0).isReplayed());

        FleetSnapshotDto.IncidentView replayed = dispatchService.replayDlq(
                dlq.get(0).getId(), "TRUCK-02", 45, true
        );
        assertEquals("REROUTED", replayed.status());
        assertTrue(dispatchService.listDlq().get(0).isReplayed());
    }

    @Test
    void benchmarkBeatsStaticBaseline() {
        BenchmarkReport report = benchmarkService.runBenchmark(12);
        assertEquals(3, report.strategies().size());
        BenchmarkReport.StrategyResult staticRes = report.strategies().get(0);
        BenchmarkReport.StrategyResult vrptwRes = report.strategies().get(2);
        assertTrue(vrptwRes.spoiledStops() < staticRes.spoiledStops());
        assertEquals(0, vrptwRes.duplicateAssignments());
    }
}
