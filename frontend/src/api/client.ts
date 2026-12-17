import type {
  BenchmarkReport,
  DeadLetterEvent,
  FleetSnapshot,
  IncidentView,
  OpsLogEntry,
} from '../types/fleet';

function resolveApiBase(raw: string | undefined): string {
  const cleaned = (raw || '').trim().replace(/\/+$/, '');
  if (!cleaned) return '';
  if (cleaned.startsWith('http://') || cleaned.startsWith('https://')) {
    return cleaned;
  }
  if (cleaned.startsWith('localhost') || cleaned.startsWith('127.0.0.1')) {
    return `http://${cleaned}`;
  }
  // Render Blueprint `fromService: property: host` passes the bare service slug (without `.onrender.com`).
  if (!cleaned.includes('.')) {
    return `https://${cleaned}.onrender.com`;
  }
  return `https://${cleaned}`;
}

const API_BASE = resolveApiBase(import.meta.env.VITE_API_BASE);

async function requestJson<T>(url: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${API_BASE}${url}`, {
    headers: { 'Content-Type': 'application/json', ...(init?.headers || {}) },
    ...init,
  });
  if (!res.ok) {
    let msg = `Request failed (${res.status})`;
    try {
      const body = await res.json();
      if (body.detail) msg = String(body.detail);
    } catch {
      // ignore non-json error bodies
    }
    throw new Error(msg);
  }
  return res.json() as Promise<T>;
}

export function getHealth(): Promise<{
  status: string;
  llmConfigured: boolean;
  llmModel: string;
  solverEngine: string;
}> {
  return requestJson('/api/health');
}

export function getFleet(): Promise<FleetSnapshot> {
  return requestJson('/api/fleet');
}

export function resetFleet(): Promise<FleetSnapshot> {
  return requestJson('/api/fleet/reset', { method: 'POST' });
}

export function controlSimulation(
  running: boolean,
  speedMultiplier?: number
): Promise<FleetSnapshot> {
  return requestJson('/api/fleet/simulation', {
    method: 'POST',
    body: JSON.stringify({ running, speedMultiplier }),
  });
}

export function simulateBreakdown(): Promise<FleetSnapshot> {
  return requestJson('/api/fleet/simulate-breakdown', { method: 'POST' });
}

export function submitIncident(payload: {
  message: string;
  truckHint?: string;
  driverPhone?: string;
  idempotencyKey?: string;
}): Promise<IncidentView> {
  return requestJson('/api/incidents', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function getDeadLetters(): Promise<DeadLetterEvent[]> {
  return requestJson('/api/ops/dlq');
}

export function replayDeadLetter(
  dlqId: string,
  payload: {
    truckOverride?: string;
    overrideDelayMin?: number;
    overrideCoolingFailed?: boolean;
  }
): Promise<IncidentView> {
  return requestJson(`/api/ops/dlq/${encodeURIComponent(dlqId)}/replay`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function getOpsLogs(): Promise<OpsLogEntry[]> {
  return requestJson('/api/ops/logs');
}

export function runBenchmarks(episodes = 12): Promise<BenchmarkReport> {
  return requestJson('/api/benchmarks/run', {
    method: 'POST',
    body: JSON.stringify({ episodes }),
  });
}

export function subscribeFleetStream(onSnapshot: (snap: FleetSnapshot) => void): () => void {
  const es = new EventSource(`${API_BASE}/api/stream/fleet`);
  es.addEventListener('snapshot', (ev) => {
    try {
      const parsed = JSON.parse((ev as MessageEvent).data) as FleetSnapshot;
      onSnapshot(parsed);
    } catch {
      // ignore malformed chunk
    }
  });
  return () => es.close();
}
