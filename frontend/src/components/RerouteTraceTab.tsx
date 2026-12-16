import type { IncidentView } from '../types/fleet';

interface Props {
  incidents: IncidentView[];
}

export function RerouteTraceTab({ incidents }: Props) {
  return (
    <div className="space-y-4">
      <div className="bg-white border border-slate-200 rounded-lg p-5">
        <h2 className="text-base font-semibold text-slate-900">
          Message Reader vs. Route Optimizer Trace
        </h2>
        <p className="text-xs text-slate-500 mt-0.5">
          AI only turns messy driver text into clean JSON fields; our Java VRPTW solver calculates the actual truck swaps.
        </p>
      </div>

      {incidents.length === 0 ? (
        <div className="bg-white border border-slate-200 rounded-lg p-6 text-sm text-slate-500">
          No driver incidents sent yet. Try one in the Live Dispatch tab to inspect the step-by-step trace.
        </div>
      ) : (
        incidents.map((inc) => (
          <div key={inc.id} className="bg-white border border-slate-200 rounded-lg p-5 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2 pb-3 border-b border-slate-100">
              <div>
                <span className="font-mono text-xs font-semibold text-slate-900">{inc.id}</span>
                <span className="ml-2 text-xs text-slate-500">
                  key: <span className="font-mono">{inc.idempotencyKey}</span>
                </span>
              </div>
              <span
                className={`text-xs px-2.5 py-0.5 rounded border font-medium ${
                  inc.status === 'REROUTED'
                    ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                    : inc.status === 'SENT_TO_DLQ'
                    ? 'bg-amber-50 text-amber-800 border-amber-200'
                    : 'bg-slate-100 text-slate-700 border-slate-200'
                }`}
              >
                {inc.status}
              </span>
            </div>

            <div className="text-sm text-slate-800 bg-slate-50 border border-slate-200 rounded px-3 py-2">
              <span className="text-xs font-semibold text-slate-500 uppercase mr-2">Driver Text:</span>
              {inc.rawMessage}
            </div>

            <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
              <div className="border border-slate-200 rounded-md p-3 space-y-2">
                <div className="text-xs font-semibold text-slate-700">
                  1. Extracted Clean Fields ({inc.parsed?.parserMode || 'n/a'})
                </div>
                <pre className="text-xs font-mono bg-slate-50 p-2.5 rounded overflow-x-auto text-slate-800">
                  {JSON.stringify(inc.parsed, null, 2)}
                </pre>
              </div>

              <div className="border border-slate-200 rounded-md p-3 space-y-2">
                <div className="text-xs font-semibold text-slate-700">
                  2. Java VRPTW Rescue Output
                </div>
                {inc.reroute ? (
                  <div className="space-y-2 text-xs">
                    <div className="flex flex-wrap gap-3 text-slate-600">
                      <span>Plan v{inc.reroute.planVersion}</span>
                      <span>Solve: {inc.reroute.solveLatencyMs} ms</span>
                      <span>Saved: ${inc.reroute.cargoValueSavedUsd.toLocaleString()}</span>
                    </div>
                    <p className="text-slate-700">{inc.reroute.notes}</p>
                    {inc.reroute.moves.length > 0 && (
                      <ul className="divide-y divide-slate-100 border border-slate-200 rounded">
                        {inc.reroute.moves.map((m) => (
                          <li key={m.stopId} className="p-2">
                            <div className="font-medium text-slate-900">
                              {m.stopId}: {m.fromTruckId} → {m.toTruckId} ($
                              {m.cargoValueUsd.toLocaleString()})
                            </div>
                            <div className="text-slate-500 mt-0.5">{m.reason}</div>
                          </li>
                        ))}
                      </ul>
                    )}
                  </div>
                ) : (
                  <p className="text-xs text-amber-700">
                    Solver skipped because the safety guardrail sent this message to Ops &amp; DLQ.
                  </p>
                )}
              </div>
            </div>
          </div>
        ))
      )}
    </div>
  );
}
