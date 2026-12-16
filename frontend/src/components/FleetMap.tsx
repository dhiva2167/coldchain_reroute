import { useEffect, useRef } from 'react';
import L from 'leaflet';
import type { StopView, TruckView } from '../types/fleet';

interface Props {
  depotLat: number;
  depotLng: number;
  trucks: TruckView[];
  stops: StopView[];
}

const TRUCK_COLORS: Record<string, string> = {
  'TRUCK-01': '#0f172a',
  'TRUCK-02': '#2563eb',
  'TRUCK-03': '#7c3aed',
  'TRUCK-04': '#0d9488',
  'TRUCK-05': '#059669',
};

function healthColor(health: TruckView['health']): string {
  if (health === 'CRITICAL') return '#dc2626';
  if (health === 'WARNING' || health === 'DELAYED') return '#d97706';
  return '#059669';
}

export function FleetMap({ depotLat, depotLng, trucks, stops }: Props) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<L.Map | null>(null);
  const layerGroupRef = useRef<L.LayerGroup | null>(null);

  useEffect(() => {
    if (!containerRef.current || mapRef.current) return;

    const map = L.map(containerRef.current, {
      center: [12.9716, 77.63],
      zoom: 12,
      zoomControl: true,
    });

    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      attribution: '&copy; OpenStreetMap contributors',
      maxZoom: 18,
    }).addTo(map);

    const group = L.layerGroup().addTo(map);
    mapRef.current = map;
    layerGroupRef.current = group;

    return () => {
      map.remove();
      mapRef.current = null;
      layerGroupRef.current = null;
    };
  }, []);

  useEffect(() => {
    const group = layerGroupRef.current;
    if (!group) return;
    group.clearLayers();

    // Central Depot marker
    L.circleMarker([depotLat, depotLng], {
      radius: 7,
      color: '#0f172a',
      fillColor: '#f8fafc',
      fillOpacity: 1,
      weight: 2,
    })
      .bindPopup('<strong>Central Cold Hub (Depot)</strong>')
      .addTo(group);

    for (const truck of trucks) {
      const assigned = stops
        .filter(
          (s) =>
            s.assignedTruckId === truck.id &&
            (s.status === 'PENDING' || s.status === 'RESCUED')
        )
        .sort((a, b) => a.sequenceOrder - b.sequenceOrder);

      const lineColor =
        truck.health === 'CRITICAL'
          ? '#dc2626'
          : TRUCK_COLORS[truck.id] || '#334155';

      // Draw actual OpenStreetMap road path to the immediate next stop
      if (truck.roadWaypoints && truck.roadWaypoints.length >= 2) {
        L.polyline(truck.roadWaypoints, {
          color: lineColor,
          weight: 3,
          opacity: 0.85,
          dashArray: truck.health === 'CRITICAL' ? '6 6' : undefined,
        }).addTo(group);
      }

      // Draw lighter connectors for upcoming stops after the first one
      if (assigned.length > 1) {
        const laterStops: L.LatLngExpression[] = assigned.map(
          (s) => [s.lat, s.lng] as L.LatLngExpression
        );
        L.polyline(laterStops, {
          color: lineColor,
          weight: 1.5,
          opacity: 0.4,
          dashArray: '4 4',
        }).addTo(group);
      }

      const truckColor = healthColor(truck.health);
      L.circleMarker([truck.lat, truck.lng], {
        radius: 9,
        color: '#ffffff',
        fillColor: truckColor,
        fillOpacity: 1,
        weight: 2.5,
      })
        .bindPopup(
          `<div style="font-size:12px;">
            <strong>${truck.id} · ${truck.name}</strong><br/>
            Driver: ${truck.driverName}<br/>
            Temp: ${truck.currentTempC.toFixed(1)}°C (Max ${truck.maxTempC}°C)<br/>
            Status: <b>${truck.health}</b>
            ${
              truck.minutesBeforeSpoil !== null
                ? `<br/>Minutes Before Spoil: <b>${truck.minutesBeforeSpoil}m</b>`
                : ''
            }
          </div>`
        )
        .addTo(group);
    }

    for (const stop of stops) {
      let fill = '#334155';
      if (stop.status === 'RESCUED') fill = '#059669';
      else if (stop.status === 'DELIVERED') fill = '#94a3b8';
      else if (stop.status === 'SPOILED') fill = '#dc2626';

      L.circleMarker([stop.lat, stop.lng], {
        radius: stop.status === 'RESCUED' ? 7 : 5.5,
        color: '#ffffff',
        fillColor: fill,
        fillOpacity: 0.95,
        weight: 1.5,
      })
        .bindPopup(
          `<div style="font-size:12px;">
            <strong>${stop.id}: ${stop.name}</strong><br/>
            Cargo: ${stop.cargoType} ($${stop.cargoValueUsd.toLocaleString()})<br/>
            Assigned: ${stop.assignedTruckId || 'Unassigned'}<br/>
            ETA: t+${Math.round(stop.etaMin)}m (Window t+${stop.windowEndMin}m)<br/>
            Status: <b>${stop.status}</b>
          </div>`
        )
        .addTo(group);
    }
  }, [depotLat, depotLng, trucks, stops]);

  return (
    <div
      ref={containerRef}
      className="w-full h-80 rounded-md border border-slate-200 bg-slate-100"
    />
  );
}
