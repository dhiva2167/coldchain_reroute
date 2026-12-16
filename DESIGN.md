# Design Notes & Interview Cheat Sheet (`ColdChain Guard`)

Everything here is written in plain language so you can explain any part of the codebase confidently in an interview.

---

## 1. Why Separate the Message Reader (AI) From the Route Optimizer (Java)?
- **What the Message Reader does (`MessageReaderService.java`):** It reads messy human driver messages like *"AC died near Silk Board, stuck 45 min"* and fills out clean Java fields (`truckId`, `extraDelayMin`, `coolingFailed`).
- **What it does NOT do:** It never picks truck routes or calculates food/vaccine spoilage math.
- **Why?** LLMs are great at understanding natural English, but terrible at strict math constraints. `SpoilageCalculator.java` computes exact minutes left before spoilage, and `RouteOptimizer.java` checks truck weight (`kg`), delivery deadlines, and cooling limits deterministically.

---

## 2. How Trucks Move on Real Streets Without Real Hardware
- **Real street paths (`OsrmClient.java`):** When a truck is assigned a stop, we call OpenStreetMap's free OSRM API once to fetch real road GPS points (`[lat, lng]`) along streets instead of drawing straight lines across buildings.
- **Digital Twin Ticker (`FleetSimulator.java`):** Every 1.5 seconds (`@Scheduled`), trucks advance along those road waypoints, temperatures fluctuate naturally (including door-open warming while unloading), and completed stops flip to `DELIVERED`.
- **Same production contract:** When a demo breakdown fires, `FleetSimulator` signs the JSON payload with HMAC-SHA256 (`X-Sensor-Signature`) and calls `processSignedTelemetry`—the exact same security pattern used by real IoT telematics providers like Samsara or Geotab.

---

## 3. How Concurrency & Security Work (Just Like WiseFlow & Scam Detector)
- **Optimistic Locking (`@Version` on `FleetState.java`):** `RouteOptimizer` solves outside DB write locks. When saving the new plan, Hibernate checks `@Version planVersion`. If two threads collide, `OptimisticLockingFailureException` is caught, logged as `OPTIMISTIC_LOCK_RETRY`, and re-solved on fresh data so zero stops are dropped or double-assigned.
- **Idempotency (`HashUtil.sha256Short`):** Duplicate alerts return the cached result immediately (`cacheHit = true`).
- **Driver Ownership & Prompt-Injection Guard:** If a `driverPhone` is passed, `FleetDispatchService` confirms that driver actually owns the reported truck. Prompt-injection phrases and unclear text (`confidence < 0.75`) are quarantined in the **Dead-Letter Queue (`DeadLetterEvent`)** for human replay.
