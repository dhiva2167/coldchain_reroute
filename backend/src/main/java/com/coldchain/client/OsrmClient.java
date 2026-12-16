package com.coldchain.client;

import com.coldchain.config.AppProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fetches real street GPS points between two locations using the free
 * OpenStreetMap OSRM API so trucks drive along real city roads instead of straight lines.
 * Falls back cleanly to interpolated points if offline or rate-limited.
 */
@Component
public class OsrmClient {

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final Map<String, List<double[]>> routeCache = new ConcurrentHashMap<>();
    private volatile long osrmSkipUntilMs = 0L;

    public OsrmClient(AppProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(1200))
                .build();
    }

    public List<double[]> getStreetRoute(double startLat, double startLng, double endLat, double endLng) {
        String key = String.format("%.4f,%.4f->%.4f,%.4f", startLat, startLng, endLat, endLng);
        List<double[]> cached = routeCache.get(key);
        if (cached != null) {
            return cached;
        }

        if (properties.isOsrmEnabled() && System.currentTimeMillis() > osrmSkipUntilMs) {
            try {
                String url = String.format(
                        "%s/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson",
                        properties.getOsrmBaseUrl(), startLng, startLat, endLng, endLat
                );
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofMillis(1500))
                        .GET()
                        .build();

                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    JsonNode root = objectMapper.readTree(response.body());
                    JsonNode coords = root.path("routes").path(0).path("geometry").path("coordinates");
                    if (coords.isArray() && coords.size() >= 2) {
                        List<double[]> waypoints = downsample(coords, 35);
                        routeCache.put(key, waypoints);
                        return waypoints;
                    }
                }
            } catch (Exception ignored) {
                // Short circuit breaker (60s) so slow/offline networks never stall startup or ticks
                osrmSkipUntilMs = System.currentTimeMillis() + 60_000L;
            }
        }

        List<double[]> fallback = interpolatePoints(startLat, startLng, endLat, endLng, 16);
        routeCache.put(key, fallback);
        return fallback;
    }

    private List<double[]> downsample(JsonNode geoJsonCoords, int maxPoints) {
        int total = geoJsonCoords.size();
        int step = Math.max(1, total / maxPoints);
        List<double[]> points = new ArrayList<>();
        for (int i = 0; i < total; i += step) {
            double lng = geoJsonCoords.get(i).get(0).asDouble();
            double lat = geoJsonCoords.get(i).get(1).asDouble();
            points.add(new double[] { lat, lng });
        }
        // Always include the exact destination point at the end
        JsonNode last = geoJsonCoords.get(total - 1);
        double endLat = last.get(1).asDouble();
        double endLng = last.get(0).asDouble();
        double[] tail = points.get(points.size() - 1);
        if (Math.abs(tail[0] - endLat) > 1e-6 || Math.abs(tail[1] - endLng) > 1e-6) {
            points.add(new double[] { endLat, endLng });
        }
        return points;
    }

    public List<double[]> interpolatePoints(double lat1, double lng1, double lat2, double lng2, int steps) {
        List<double[]> pts = new ArrayList<>();
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            pts.add(new double[] {
                    Math.round((lat1 + (lat2 - lat1) * t) * 100000.0) / 100000.0,
                    Math.round((lng1 + (lng2 - lng1) * t) * 100000.0) / 100000.0
            });
        }
        return pts;
    }
}
