package com.coldchain.util;

/**
 * Simple GPS distance and urban driving-time helper.
 */
public final class GeoHelper {

    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double CITY_ROAD_FACTOR = 1.35;
    private static final double AVG_CITY_SPEED_KM_PER_MIN = 0.45; // ~27 km/h

    private GeoHelper() {
    }

    public static double distanceKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_KM * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public static int estimateDriveMinutes(double lat1, double lng1, double lat2, double lng2) {
        double roadKm = distanceKm(lat1, lng1, lat2, lng2) * CITY_ROAD_FACTOR;
        if (roadKm <= 0.05) {
            return 0;
        }
        return Math.max(1, (int) Math.round(roadKm / AVG_CITY_SPEED_KM_PER_MIN));
    }
}
