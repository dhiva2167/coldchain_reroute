export type TruckHealth = 'HEALTHY' | 'WARNING' | 'DELAYED' | 'CRITICAL';
export type StopStatus = 'PENDING' | 'RESCUED' | 'DELIVERED' | 'SPOILED';

export interface TruckView {
  id: string;
  name: string;
  driverName: string;
  driverPhone: string;
  lat: number;
  lng: number;
  currentTempC: number;
  maxTempC: number;
  tempSlopeCPerMin: number;
  capacityKg: number;
  usedCapacityKg: number;
  delayMinutes: number;
  health: TruckHealth;
  minutesBeforeSpoil: number | null;
  roadWaypoints: [number, number][];
}

export interface StopView {
  id: string;
  name: string;
  cargoType: string;
  lat: number;
  lng: number;
  demandKg: number;
  cargoValueUsd: number;
  maxTempC: number;
  windowStartMin: number;
  windowEndMin: number;
  assignedTruckId: string | null;
  sequenceOrder: number;
  etaMin: number;
  status: StopStatus;
}

export interface ParsedIncident {
  truckId: string | null;
  incidentType: string;
  extraDelayMin: number;
  tempSlopeCPerMin: number;
  coolingFailed: boolean;
  blockedArea: string | null;
  confidence: number;
  parserMode: string;
  reasoning: string;
}

export interface StopMove {
  stopId: string;
  stopName: string;
  cargoType: string;
  cargoValueUsd: number;
  fromTruckId: string;
  toTruckId: string;
  reason: string;
}

export interface RerouteSummary {
  planVersion: number;
  solveLatencyMs: number;
  rescuedStopsCount: number;
  cargoValueSavedUsd: number;
  unservedStopsCount: number;
  moves: StopMove[];
  notes: string;
}

export interface IncidentView {
  id: string;
  idempotencyKey: string;
  rawMessage: string;
  status: string;
  parsed: ParsedIncident | null;
  reroute: RerouteSummary | null;
  cacheHit: boolean;
  createdAt: string;
}

export interface OpsMetrics {
  totalTrucks: number;
  atRiskCargoUsd: number;
  totalCargoSavedUsd: number;
  totalReroutes: number;
  avgSolveMs: number;
  optimisticConflicts: number;
  idempotencyHits: number;
  dlqOpenCount: number;
}

export interface FleetSnapshot {
  planVersion: number;
  simMinute: number;
  simulationRunning: boolean;
  speedMultiplier: number;
  depotLat: number;
  depotLng: number;
  trucks: TruckView[];
  stops: StopView[];
  recentIncidents: IncidentView[];
  opsMetrics: OpsMetrics;
  lastReroute: RerouteSummary | null;
}

export interface DeadLetterEvent {
  id: string;
  incidentId: string;
  rawMessage: string;
  reason: string;
  attempts: number;
  replayed: boolean;
  createdAt: string;
}

export interface OpsLogEntry {
  id: number;
  eventType: string;
  detail: string;
  createdAt: string;
}

export interface BenchmarkStrategyResult {
  strategy: string;
  spoiledStops: number;
  spoilageRatePct: number;
  lateSlaMisses: number;
  cargoLostUsd: number;
  cargoPreservedUsd: number;
  p50SolveMs: number;
  p95SolveMs: number;
  duplicateAssignments: number;
}

export interface BenchmarkReport {
  episodes: number;
  totalStopsEvaluated: number;
  totalCargoValueUsd: number;
  solverEngine: string;
  strategies: BenchmarkStrategyResult[];
}
