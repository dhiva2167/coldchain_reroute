package com.coldchain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

@Entity
@Table(name = "trucks")
public class Truck {

    @Id
    private String id;

    private String name;
    private String driverName;
    private String driverPhone;

    private double lat;
    private double lng;

    private double currentTempC;
    private double maxTempC;
    private double tempSlopeCPerMin;

    private int capacityKg;
    private int usedCapacityKg;
    private int delayMinutes;
    private int doorOpenTicks;

    @Enumerated(EnumType.STRING)
    private TruckHealth health = TruckHealth.HEALTHY;

    // Stores real street GPS waypoints as JSON: [[lat,lng], [lat,lng], ...]
    @Lob
    @Column(columnDefinition = "TEXT")
    private String routeWaypointsJson;

    private int waypointIndex = 0;

    public Truck() {
    }

    public Truck(
            String id,
            String name,
            String driverName,
            String driverPhone,
            double lat,
            double lng,
            double currentTempC,
            double maxTempC,
            int capacityKg
    ) {
        this.id = id;
        this.name = name;
        this.driverName = driverName;
        this.driverPhone = driverPhone;
        this.lat = lat;
        this.lng = lng;
        this.currentTempC = currentTempC;
        this.maxTempC = maxTempC;
        this.capacityKg = capacityKg;
        this.health = TruckHealth.HEALTHY;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDriverName() {
        return driverName;
    }

    public void setDriverName(String driverName) {
        this.driverName = driverName;
    }

    public String getDriverPhone() {
        return driverPhone;
    }

    public void setDriverPhone(String driverPhone) {
        this.driverPhone = driverPhone;
    }

    public double getLat() {
        return lat;
    }

    public void setLat(double lat) {
        this.lat = lat;
    }

    public double getLng() {
        return lng;
    }

    public void setLng(double lng) {
        this.lng = lng;
    }

    public double getCurrentTempC() {
        return currentTempC;
    }

    public void setCurrentTempC(double currentTempC) {
        this.currentTempC = currentTempC;
    }

    public double getMaxTempC() {
        return maxTempC;
    }

    public void setMaxTempC(double maxTempC) {
        this.maxTempC = maxTempC;
    }

    public double getTempSlopeCPerMin() {
        return tempSlopeCPerMin;
    }

    public void setTempSlopeCPerMin(double tempSlopeCPerMin) {
        this.tempSlopeCPerMin = tempSlopeCPerMin;
    }

    public int getCapacityKg() {
        return capacityKg;
    }

    public void setCapacityKg(int capacityKg) {
        this.capacityKg = capacityKg;
    }

    public int getUsedCapacityKg() {
        return usedCapacityKg;
    }

    public void setUsedCapacityKg(int usedCapacityKg) {
        this.usedCapacityKg = usedCapacityKg;
    }

    public int getDelayMinutes() {
        return delayMinutes;
    }

    public void setDelayMinutes(int delayMinutes) {
        this.delayMinutes = delayMinutes;
    }

    public int getDoorOpenTicks() {
        return doorOpenTicks;
    }

    public void setDoorOpenTicks(int doorOpenTicks) {
        this.doorOpenTicks = doorOpenTicks;
    }

    public TruckHealth getHealth() {
        return health;
    }

    public void setHealth(TruckHealth health) {
        this.health = health;
    }

    public String getRouteWaypointsJson() {
        return routeWaypointsJson;
    }

    public void setRouteWaypointsJson(String routeWaypointsJson) {
        this.routeWaypointsJson = routeWaypointsJson;
    }

    public int getWaypointIndex() {
        return waypointIndex;
    }

    public void setWaypointIndex(int waypointIndex) {
        this.waypointIndex = waypointIndex;
    }
}
