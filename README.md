# ColdChain Guard — Disruption-Aware Cold-Chain & Fleet Re-Routing Engine

A real-time cold-chain logistics platform built with **Java 21**, **Spring Boot 4.1**, **Spring Data JPA (`@Version` Optimistic Locking)**, **MySQL 8 (Cloud / Aiven or Local)**, **OpenStreetMap OSRM Street Routing**, **Server-Sent Events (SSE)**, and a **React + TypeScript + Leaflet** operations console.

Unlike simple "ask an LLM to pick truck routes" demos, this system separates responsibilities cleanly:
- **Message Reader (`MessageReaderService.java`):** Converts unstructured driver texts into validated JSON constraints (calls Gemini if `LLM_API_KEY` is configured, or uses a clean Java rule reader offline), guarded against prompt injection and low-confidence guesses.
- **Spoilage Physics (`SpoilageCalculator.java`):** Deterministic thermal math computing exact minutes left before cargo crosses its safe temperature threshold.
- **Java VRPTW Solver (`RouteOptimizer.java`):** Re-assigns at-risk cargo onto nearby healthy trucks while strictly enforcing weight capacity (`kg`), customer delivery deadlines, and thermal spoilage ceilings.
- **Digital Twin Street Simulator (`FleetSimulator.java` + `OsrmClient.java`):** Moves trucks automatically every 1.5s along real OpenStreetMap street waypoints with realistic temperature fluctuations, door-open unloading heat bumps, and HMAC-SHA256 signed sensor pings.

---

## Architecture

```mermaid
flowchart LR
    SIM["Digital Twin (@Scheduled 1.5s + OSRM)"] -->|"HMAC-SHA256 Signed Sensor Ping"| TEL["POST /api/telemetry"]
    UI["React + TypeScript + Leaflet UI"] -->|"POST /api/incidents (+ Idempotency-Key)"| IDEM["SHA-256 Idempotency Check"]
    IDEM -->|"Duplicate hit"| CACHE["Return Cached Verdict"]
    IDEM -->|"New message"| AI["MessageReaderService (Gemini / Java Rules)"]
    AI -->|"Confidence < 0.75 / Injection / Wrong Driver"| DLQ["Dead-Letter Queue (Replayable)"]
    AI -->|"Validated Constraints"| OPT["RouteOptimizer (Java VRPTW)"]
    TEL -->|"Health != HEALTHY"| OPT
    OPT -->|"JPA @Version Optimistic Lock"| DB[("MySQL 8 (Aiven Cloud / Local)")]
    DB -->|"OptimisticLockingFailureException -> retry"| OPT
    DB -->|"Live SseEmitter Push"| UI
```

---

## Measured Ablation Benchmark (Java Spring Boot)

Measured via `POST /api/benchmarks/run` across **15 seeded disrupted shifts** (**240 total deliveries**, **\$1,098,588** total cargo value, `solverEngine = java_vrptw_pure`):

| Strategy | Spoiled Stops | Spoilage Rate | Late SLA Misses | Cargo Lost | p50 / p95 Solve | Duplicate Stops |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: |
| Static Routes (No Re-Routing) | 60 | 25.0% | 7 | \$277,253 | 0.05 / 0.05 ms | 0 |
| Naive Nearest-Truck Greedy | 24 | 10.0% | 24 | \$101,533 | 0.25 / 1.35 ms | 0 |
| **ColdChain Guard (Java VRPTW + `@Version`)** | **0** | **0.0%** | **0** | **\$0** | **0.84 / 1.55 ms** | **0** |

---

## Key Engineering Highlights

- **Live Moving Fleet Without Real Hardware:** `OsrmClient` fetches real OpenStreetMap street waypoints (`router.project-osrm.org`, with a 1.5s timeout + 60s circuit-breaker fallback), and `FleetSimulator` drives trucks down real streets automatically with `Live / Pause` and `1x / 2x` speed controls.
- **Security Controls (`WiseFlow` & `Scam Detector` Patterns):**
  - **Signed Sensor Webhooks:** `SensorSignatureUtil` verifies `X-Sensor-Signature` HMAC-SHA256 headers on raw JSON telemetry payloads (`401 Unauthorized` on forged/invalid signatures).
  - **Driver-to-Truck Ownership:** When `driverPhone` is provided on an incident report, `FleetDispatchService` verifies the driver owns the reported truck before mutating routes.
  - **Prompt-Injection Guardrail:** Untrusted driver text is isolated inside `<driver_message>` tags; injection phrases or vague messages (`confidence < 0.75`) are quarantined in `DeadLetterEvent`.
- **Optimistic Concurrency Control (`@Version`):** `RouteOptimizer` solves outside write locks; JPA `@Version` catches concurrent route collisions (`OptimisticLockingFailureException`), logs `OPTIMISTIC_LOCK_RETRY`, and re-solves cleanly with **0 lost or duplicate stops**.
- **SHA-256 Idempotency & Replayable DLQ:** Repeat driver alerts hit the `idempotencyKey` index and return cached verdicts immediately; operators can fix and replay quarantined DLQ messages from **Ops & DLQ**.

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Backend** | Java 17/21, Spring Boot 4.1.0, Spring WebMVC, Bean Validation, Spring Scheduling |
| **Database & Locking** | MySQL 8 (Aiven Cloud MySQL or Local), Spring Data JPA, Hibernate ORM (`@Version` optimistic locking); H2 in-memory for JUnit tests |
| **Routing & Maps** | Pure-Java VRPTW Optimizer (`RouteOptimizer`), OpenStreetMap OSRM API, Leaflet |
| **AI Integration** | Gemini OpenAI-compatible Chat Completions API (optional via `LLM_API_KEY`) + Java rule fallback |
| **Live Streaming** | Server-Sent Events (`SseEmitter`) pushed automatically on every tick and re-route |
| **Frontend** | React 19, TypeScript, Vite 6, Tailwind CSS v4 (`@tailwindcss/vite`), Lucide icons |
| **Testing & CI** | JUnit 5, `@SpringBootTest`, multi-threaded `ExecutorService` burst test, GitHub Actions |

---

## REST & SSE API Reference

### Fleet & Live Simulation

| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `GET` | `/api/health` | Returns backend health, active AI mode (`java_rule_reader` or LLM model), and `solverEngine` |
| `GET` | `/api/fleet` | Returns current `FleetSnapshotDto` (`planVersion`, `simMinute`, trucks, OSRM waypoints, stops, KPIs) |
| `POST` | `/api/fleet/reset` | Resets the shift back to 5 healthy trucks and 12 scheduled medical/dairy stops |
| `POST` | `/api/fleet/simulation` | Controls live background movement (`{"running": true, "speedMultiplier": 1 \| 2}`) |
| `POST` | `/api/fleet/simulate-breakdown` | Triggers a signed HMAC sensor breakdown on a healthy truck for instant rescue demos |
| `GET` | `/api/stream/fleet` | Server-Sent Events (`text/event-stream`) emitting named `"snapshot"` updates in real time |

### Incidents, Telemetry & Benchmarks

| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `POST` | `/api/incidents` | Parses a driver message (optional `Idempotency-Key` header); triggers rescue or quarantines to DLQ |
| `POST` | `/api/telemetry` | Accepts IoT sensor updates; verifies `X-Sensor-Signature` HMAC-SHA256 when provided (`401` if invalid) |
| `POST` | `/api/benchmarks/run` | Runs the 3-strategy ablation simulation (`{"episodes": 12}`) and returns latency/spoilage metrics |

### Operations & Dead-Letter Queue (DLQ)

| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `GET` | `/api/ops/dlq` | Lists blocked, low-confidence, or unauthorized incidents held in the Dead-Letter Queue |
| `POST` | `/api/ops/dlq/{dlqId}/replay` | Replays a DLQ event with operator overrides (`truckOverride`, `overrideDelayMin`, `overrideCoolingFailed`) |
| `GET` | `/api/ops/logs` | Returns the latest 35 audit events (`OR_TOOLS_STYLE_REROUTE`, `IDEMPOTENCY_HIT`, `OPTIMISTIC_LOCK_RETRY`, etc.) |

---

### Example Requests

#### Submit a Driver Incident
```bash
curl -X POST http://127.0.0.1:8000/api/incidents \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: driver-alert-001" \
  -d '{
    "message": "Compressor died on TRUCK-02 near Silk Board flyover, stuck 45 min!",
    "truckHint": "TRUCK-02"
  }'
```

#### Send a Signed Telemetry Webhook Ping
```bash
# Signature = HMAC-SHA256(raw_json_body, SENSOR_WEBHOOK_SECRET)
curl -X POST http://127.0.0.1:8000/api/telemetry \
  -H "Content-Type: application/json" \
  -H "X-Sensor-Signature: <hex-hmac-sha256>" \
  -d '{
    "truckId": "TRUCK-02",
    "currentTempC": 5.9,
    "tempSlopeCPerMin": 0.35,
    "delayMinutes": 40
  }'
```

---

## Project Structure

```text
coldchain-reroute/
├── .env.example                        # Optional LLM_API_KEY & webhook secret template
├── DESIGN.md                           # Plain-English architecture & interview guide
├── docker-compose.yml
├── start.ps1                           # Optional Windows PowerShell launcher
├── backend/                            # Java + Spring Boot 4.1 + Maven
│   ├── pom.xml
│   ├── mvnw.cmd
│   └── src/
│       ├── main/java/com/coldchain/
│       │   ├── client/OsrmClient.java
│       │   ├── config/                 # AppProperties, CorsConfig
│       │   ├── controller/             # FleetController, IncidentController, OpsController
│       │   ├── dto/                    # Java records for requests, responses & benchmarks
│       │   ├── model/                  # JPA @Entity classes (@Version on FleetState)
│       │   ├── repository/             # Spring Data JPA repositories
│       │   ├── service/                # SpoilageCalculator, MessageReaderService, RouteOptimizer,
│       │   │                           # FleetDispatchService, FleetSimulator, BenchmarkService
│       │   └── util/                   # GeoHelper, HashUtil, SensorSignatureUtil
│       └── test/java/com/coldchain/    # Unit, concurrency burst, security & benchmark tests
└── frontend/                           # React 19 + TypeScript + Vite + Tailwind + Leaflet
    └── src/
        ├── api/client.ts               # Typed fetch wrappers & EventSource SSE stream
        ├── types/fleet.ts
        └── components/
            ├── DispatchTab.tsx         # Live controls, Message Reader, truck sensors & schedule
            ├── FleetMap.tsx            # Live OpenStreetMap Leaflet street map
            ├── RerouteTraceTab.tsx     # Extracted JSON vs. VRPTW Rescue trace
            ├── BenchmarksTab.tsx       # Live strategy comparison runner
            └── OpsTab.tsx              # Dead-Letter Queue replay & concurrency audit log
```

---

## Environment Variables

| Variable | Default | Description |
| :--- | :--- | :--- |
| `DATABASE_URL` | `jdbc:mysql://localhost:3306/coldchain?...` | MySQL JDBC URL (e.g. `jdbc:mysql://<host>:<port>/defaultdb?sslMode=REQUIRED` for Aiven) |
| `DB_USERNAME` | `root` | MySQL username (`avnadmin` on Aiven) |
| `DB_PASSWORD` | *(empty)* | MySQL password |
| `LLM_API_KEY` | *(empty)* | Optional Gemini or OpenAI-compatible key. Leave blank to use the built-in Java rule reader |
| `LLM_BASE_URL` | `https://generativelanguage.googleapis.com/v1beta/openai` | OpenAI-compatible completions endpoint |
| `LLM_MODEL` | `gemini-2.5-flash` | Model name when `LLM_API_KEY` is provided |
| `SENSOR_WEBHOOK_SECRET` | `coldchain-local-sensor-secret` | Shared secret for verifying `X-Sensor-Signature` HMAC headers |
| `OSRM_ENABLED` | `true` | Enables live OpenStreetMap OSRM street waypoints (`false` uses straight-line interpolation) |

---

## Running Locally

### Prerequisites
- **Java 17+** (verified with Java 21)
- **Node.js 22+** and **npm**
- **MySQL 8+** (local MySQL or a free cloud MySQL instance like **Aiven** / **TiDB Cloud**; unit tests run in-memory via H2)

### 1. Backend (`http://127.0.0.1:8000`)
```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

Run all backend tests (unit, security, 6-thread `@Version` concurrency burst, and benchmark verification):
```powershell
.\mvnw.cmd test
```

### 2. Frontend (`http://localhost:5173`)
```powershell
cd frontend
npm install
npm run dev
```

Build production bundle:
```powershell
npm run build
```

### 3. Docker Compose *(Optional)*
```bash
docker compose up --build
```

### 4. Deploy on Render *(Free Blueprint + Cloud MySQL)*
1. Create a free cloud MySQL database (e.g., **Aiven for MySQL** or **TiDB Cloud Serverless**) and copy its host, port, database name, username, and password.
2. Push your repo to GitHub and open **Render Dashboard → New → Blueprint**.
3. Connect this repository — [render.yaml](render.yaml) provisions:
   - `coldchain-guard-api` (Docker Web Service from `backend/Dockerfile`, binding `$PORT` with `/api/health` check)
   - `coldchain-guard-ui` (Static Site from `frontend/`, wired to the API via `VITE_API_BASE`)
4. When Render prompts for environment variables on `coldchain-guard-api`, paste:
   - `DATABASE_URL`: `jdbc:mysql://<your-host>:<port>/<your-db>?sslMode=REQUIRED`
   - `DB_USERNAME`: your MySQL username (e.g. `avnadmin`)
   - `DB_PASSWORD`: your MySQL password
   - `LLM_API_KEY`: optional Gemini API key (leave blank to use the offline Java rule reader)
