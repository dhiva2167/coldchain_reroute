import { useCallback, useEffect, useState } from 'react';
import { Snowflake } from 'lucide-react';
import { getFleet, getHealth, subscribeFleetStream } from './api/client';
import { BenchmarksTab } from './components/BenchmarksTab';
import { DispatchTab } from './components/DispatchTab';
import { OpsTab } from './components/OpsTab';
import { RerouteTraceTab } from './components/RerouteTraceTab';
import type { FleetSnapshot } from './types/fleet';

type Tab = 'dispatch' | 'trace' | 'benchmarks' | 'ops';

export default function App() {
  const [tab, setTab] = useState<Tab>('dispatch');
  const [snapshot, setSnapshot] = useState<FleetSnapshot | null>(null);
  const [llmMode, setLlmMode] = useState<string>('loading...');
  const [backendError, setBackendError] = useState<string | null>(null);

  const refreshFleet = useCallback(async () => {
    try {
      const [fleet, health] = await Promise.all([getFleet(), getHealth()]);
      setSnapshot(fleet);
      setLlmMode(health.llmConfigured ? health.llmModel : 'Java rule reader');
      setBackendError(null);
    } catch (err) {
      setBackendError(
        err instanceof Error ? err.message : 'Unable to reach ColdChain Guard Spring Boot API (port 8000).'
      );
    }
  }, []);

  useEffect(() => {
    refreshFleet();
    const unsub = subscribeFleetStream((liveSnap) => {
      setSnapshot(liveSnap);
      setBackendError(null);
    });
    return () => unsub();
  }, [refreshFleet]);

  const tabs: { id: Tab; label: string }[] = [
    { id: 'dispatch', label: 'Live Dispatch' },
    { id: 'trace', label: 'Message & Route Trace' },
    { id: 'benchmarks', label: 'Simulation & Benchmarks' },
    { id: 'ops', label: 'Ops & DLQ' },
  ];

  const metrics = snapshot?.opsMetrics;

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900">
      <header className="bg-white border-b border-slate-200">
        <div className="max-w-6xl mx-auto px-4 py-4 flex flex-wrap items-center justify-between gap-4">
          <div className="flex items-center gap-2.5">
            <Snowflake className="w-6 h-6 text-slate-900" />
            <div>
              <h1 className="text-lg font-semibold leading-tight">ColdChain Guard</h1>
              <p className="text-xs text-slate-500">
                Spring Boot + Java VRPTW + @Version Locks + Message Reader ({llmMode})
              </p>
            </div>
          </div>

          <div className="flex flex-wrap gap-6 text-sm">
            <div>
              <div className="text-xs text-slate-500">Trucks</div>
              <div className="font-semibold tabular-nums">
                {metrics ? metrics.totalTrucks : '—'}
              </div>
            </div>
            <div>
              <div className="text-xs text-slate-500">At-Risk Cargo</div>
              <div className="font-semibold text-amber-700 tabular-nums">
                {metrics ? `$${metrics.atRiskCargoUsd.toLocaleString()}` : '—'}
              </div>
            </div>
            <div>
              <div className="text-xs text-slate-500">Cargo Saved</div>
              <div className="font-semibold text-emerald-700 tabular-nums">
                {metrics ? `$${metrics.totalCargoSavedUsd.toLocaleString()}` : '—'}
              </div>
            </div>
            <div>
              <div className="text-xs text-slate-500">Avg Solve</div>
              <div className="font-semibold tabular-nums">
                {metrics ? `${metrics.avgSolveMs} ms` : '—'}
              </div>
            </div>
          </div>
        </div>

        <div className="max-w-6xl mx-auto px-4 flex gap-6 border-t border-slate-100">
          {tabs.map((t) => (
            <button
              key={t.id}
              type="button"
              onClick={() => setTab(t.id)}
              className={`py-2.5 text-sm font-medium border-b-2 transition-colors ${
                tab === t.id
                  ? 'border-slate-900 text-slate-900'
                  : 'border-transparent text-slate-500 hover:text-slate-800'
              }`}
            >
              {t.label}
              {t.id === 'ops' && metrics && metrics.dlqOpenCount > 0 && (
                <span className="ml-1.5 text-[11px] px-1.5 py-0.5 rounded-full bg-amber-100 text-amber-800">
                  {metrics.dlqOpenCount}
                </span>
              )}
            </button>
          ))}
        </div>
      </header>

      <main className="max-w-6xl mx-auto px-4 py-6">
        {backendError && (
          <div className="mb-4 bg-red-50 border border-red-200 text-red-700 rounded-lg px-4 py-3 text-sm">
            {backendError}
          </div>
        )}

        {!snapshot ? (
          <div className="bg-white border border-slate-200 rounded-lg p-6 text-sm text-slate-500">
            Connecting to ColdChain Guard Spring Boot server...
          </div>
        ) : (
          <>
            {tab === 'dispatch' && (
              <DispatchTab snapshot={snapshot} onSnapshotUpdate={setSnapshot} />
            )}
            {tab === 'trace' && <RerouteTraceTab incidents={snapshot.recentIncidents} />}
            {tab === 'benchmarks' && <BenchmarksTab />}
            {tab === 'ops' && (
              <OpsTab trucks={snapshot.trucks} onReplaySuccess={() => refreshFleet()} />
            )}
          </>
        )}
      </main>
    </div>
  );
}
