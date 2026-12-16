import { useCallback, useEffect, useState } from 'react';
import { RefreshCw } from 'lucide-react';
import { getDeadLetters, getOpsLogs, replayDeadLetter } from '../api/client';
import type { DeadLetterEvent, OpsLogEntry, TruckView } from '../types/fleet';

interface Props {
  trucks: TruckView[];
  onReplaySuccess: () => void;
}

export function OpsTab({ trucks, onReplaySuccess }: Props) {
  const [events, setEvents] = useState<DeadLetterEvent[]>([]);
  const [logs, setLogs] = useState<OpsLogEntry[]>([]);
  const [loading, setLoading] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [truckOverrides, setTruckOverrides] = useState<Record<string, string>>({});

  const loadOps = useCallback(async () => {
    setLoading(true);
    try {
      const [dlq, audit] = await Promise.all([getDeadLetters(), getOpsLogs()]);
      setEvents(dlq);
      setLogs(audit);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadOps().catch(() => {});
  }, [loadOps]);

  async function handleReplay(ev: DeadLetterEvent) {
    setNotice(null);
    const chosenTruck = truckOverrides[ev.id] || trucks[1]?.id || 'TRUCK-02';
    try {
      const res = await replayDeadLetter(ev.id, {
        truckOverride: chosenTruck,
        overrideDelayMin: 35,
        overrideCoolingFailed: true,
      });
      setNotice(`Replayed ${ev.id} with ${chosenTruck} → ${res.status}.`);
      await loadOps();
      onReplaySuccess();
    } catch (err) {
      setNotice(err instanceof Error ? err.message : 'Replay failed');
    }
  }

  return (
    <div className="space-y-5">
      <div className="bg-white border border-slate-200 rounded-lg p-5 space-y-4">
        <div className="flex items-center justify-between">
          <div>
            <h2 className="text-base font-semibold text-slate-900">Dead Letter Queue (DLQ)</h2>
            <p className="text-xs text-slate-500 mt-0.5">
              Unclear driver reports, wrong-truck spoofing attempts, or prompt injections land here for operator replay.
            </p>
          </div>
          <button
            type="button"
            onClick={() => loadOps()}
            disabled={loading}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md border border-slate-300 text-xs font-medium text-slate-700 hover:bg-slate-50"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
            Refresh
          </button>
        </div>

        {notice && (
          <div className="text-xs bg-slate-100 border border-slate-200 rounded px-3 py-2 text-slate-800">
            {notice}
          </div>
        )}

        {events.length === 0 ? (
          <p className="text-sm text-slate-500 py-4">No messages in the Dead Letter Queue.</p>
        ) : (
          <div className="overflow-x-auto border border-slate-200 rounded-md">
            <table className="w-full text-left text-sm">
              <thead className="bg-slate-50 text-xs text-slate-500 border-b border-slate-200">
                <tr>
                  <th className="px-3 py-2 font-medium">DLQ ID</th>
                  <th className="px-3 py-2 font-medium">Raw Message</th>
                  <th className="px-3 py-2 font-medium">Guardrail Reason</th>
                  <th className="px-3 py-2 font-medium">Status</th>
                  <th className="px-3 py-2 font-medium text-right">Operator Replay</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {events.map((ev) => (
                  <tr key={ev.id}>
                    <td className="px-3 py-2 font-mono text-xs text-slate-800">{ev.id}</td>
                    <td className="px-3 py-2 text-xs text-slate-700 max-w-xs truncate">
                      {ev.rawMessage}
                    </td>
                    <td className="px-3 py-2 text-xs text-red-700 max-w-xs truncate">
                      {ev.reason}
                    </td>
                    <td className="px-3 py-2 text-xs">
                      {ev.replayed ? (
                        <span className="text-emerald-700 font-medium">Replayed</span>
                      ) : (
                        <span className="text-amber-700 font-medium">Needs Review</span>
                      )}
                    </td>
                    <td className="px-3 py-2 text-right">
                      <div className="inline-flex items-center gap-2">
                        <select
                          value={truckOverrides[ev.id] || trucks[1]?.id || 'TRUCK-02'}
                          onChange={(e) =>
                            setTruckOverrides((prev) => ({
                              ...prev,
                              [ev.id]: e.target.value,
                            }))
                          }
                          className="rounded border border-slate-300 bg-white px-2 py-1 text-xs"
                        >
                          {trucks.map((t) => (
                            <option key={t.id} value={t.id}>
                              {t.id}
                            </option>
                          ))}
                        </select>
                        <button
                          type="button"
                          onClick={() => handleReplay(ev)}
                          className="px-2.5 py-1 rounded border border-slate-300 text-xs font-medium hover:bg-slate-100"
                        >
                          Replay
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <div className="bg-white border border-slate-200 rounded-lg p-5 space-y-3">
        <h2 className="text-base font-semibold text-slate-900">
          System &amp; Concurrency Audit Log
        </h2>
        <div className="divide-y divide-slate-100 border border-slate-200 rounded-md max-h-80 overflow-y-auto">
          {logs.map((entry) => (
            <div key={entry.id} className="px-3 py-2 flex flex-wrap items-center justify-between gap-2 text-xs">
              <div className="flex items-center gap-2">
                <span className="font-mono font-semibold text-slate-800 px-1.5 py-0.5 rounded bg-slate-100">
                  {entry.eventType}
                </span>
                <span className="text-slate-700">{entry.detail}</span>
              </div>
              <span className="font-mono text-slate-400">
                {new Date(entry.createdAt).toLocaleTimeString()}
              </span>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}
