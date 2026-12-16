import { useState } from 'react';
import { Play } from 'lucide-react';
import { runBenchmarks } from '../api/client';
import type { BenchmarkReport } from '../types/fleet';

export function BenchmarksTab() {
  const [episodes, setEpisodes] = useState(12);
  const [running, setRunning] = useState(false);
  const [report, setReport] = useState<BenchmarkReport | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function handleRun() {
    setRunning(true);
    setError(null);
    try {
      setReport(await runBenchmarks(episodes));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Benchmark failed');
    } finally {
      setRunning(false);
    }
  }

  return (
    <div className="space-y-5">
      <div className="bg-white border border-slate-200 rounded-lg p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold text-slate-900">
              Shift Simulation &amp; Strategy Comparison
            </h2>
            <p className="text-xs text-slate-500 mt-0.5">
              Compares Static Routes vs. Naive Nearest-Truck vs. our Java VRPTW Solver across identical breakdowns.
            </p>
          </div>

          <div className="flex items-center gap-2">
            <select
              value={episodes}
              onChange={(e) => setEpisodes(Number(e.target.value))}
              className="rounded-md border border-slate-300 bg-white px-2.5 py-1.5 text-sm"
            >
              <option value={5}>5 shifts (80 stops)</option>
              <option value={12}>12 shifts (192 stops)</option>
              <option value={20}>20 shifts (320 stops)</option>
            </select>
            <button
              type="button"
              onClick={handleRun}
              disabled={running}
              className="inline-flex items-center gap-1.5 px-4 py-1.5 rounded-md bg-slate-900 text-white text-sm font-medium hover:bg-slate-800 disabled:opacity-50"
            >
              <Play className="w-3.5 h-3.5" />
              {running ? 'Running...' : 'Run Benchmark'}
            </button>
          </div>
        </div>

        {error && (
          <div className="text-sm text-red-700 bg-red-50 border border-red-200 rounded px-3 py-2">
            {error}
          </div>
        )}

        {!report ? (
          <p className="text-sm text-slate-500 py-4">
            Click <strong>Run Benchmark</strong> to measure spoilage rate, cargo preserved, solve latency, and duplicate-assignment safety.
          </p>
        ) : (
          <div className="space-y-4">
            <div className="text-xs text-slate-600">
              Evaluated <strong>{report.episodes}</strong> shifts (
              <strong>{report.totalStopsEvaluated}</strong> total deliveries,{' '}
              <strong>${report.totalCargoValueUsd.toLocaleString()}</strong> cargo value) with{' '}
              <span className="font-mono">{report.solverEngine}</span>:
            </div>

            <div className="overflow-x-auto border border-slate-200 rounded-md">
              <table className="w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs text-slate-500 border-b border-slate-200">
                  <tr>
                    <th className="px-3 py-2 font-medium">Strategy</th>
                    <th className="px-3 py-2 font-medium">Spoiled Stops</th>
                    <th className="px-3 py-2 font-medium">Spoilage Rate</th>
                    <th className="px-3 py-2 font-medium">Cargo Lost</th>
                    <th className="px-3 py-2 font-medium">Cargo Preserved</th>
                    <th className="px-3 py-2 font-medium">p50 / p95 (ms)</th>
                    <th className="px-3 py-2 font-medium">Duplicate Stops</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {report.strategies.map((s, idx) => (
                    <tr
                      key={s.strategy}
                      className={idx === 2 ? 'bg-emerald-50/40 font-medium' : ''}
                    >
                      <td className="px-3 py-2 text-slate-900">{s.strategy}</td>
                      <td className="px-3 py-2 tabular-nums">{s.spoiledStops}</td>
                      <td className="px-3 py-2 tabular-nums">
                        <span className={idx === 2 ? 'text-emerald-700 font-semibold' : 'text-red-700'}>
                          {s.spoilageRatePct}%
                        </span>
                      </td>
                      <td className="px-3 py-2 tabular-nums text-red-700">
                        ${s.cargoLostUsd.toLocaleString()}
                      </td>
                      <td className="px-3 py-2 tabular-nums text-emerald-700">
                        ${s.cargoPreservedUsd.toLocaleString()}
                      </td>
                      <td className="px-3 py-2 font-mono text-xs tabular-nums">
                        {s.p50SolveMs} / {s.p95SolveMs} ms
                      </td>
                      <td className="px-3 py-2 tabular-nums">{s.duplicateAssignments}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
