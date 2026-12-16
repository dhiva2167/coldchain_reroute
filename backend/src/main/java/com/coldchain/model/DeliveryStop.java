package com.coldchain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "delivery_stops")
public class DeliveryStop {

    @Id
    private String id;

    private String name;
    private String cargoType;

    private double lat;
    private double lng;

    private int demandKg;
    private double cargoValueUsd;
    private double maxTempC;

    private int windowStartMin;
    private int windowEndMin;

    private String assignedTruckId;
    private int sequenceOrder;
    private double etaMin;

    @Enumerated(EnumType.STRING)
    private StopStatus status = StopStatus.PENDING;

    public DeliveryStop() {
    }

    public DeliveryStop(
            String id,
            String name,
            String cargoType,
            double lat,
            double lng,
            int demandKg,
            double cargoValueUsd,
            double maxTempC,
            int windowStartMin,
            int windowEndMin,
            String assignedTruckId,
            int sequenceOrder,
            double etaMin
    ) {
        this.id = id;
        this.name = name;
        this.cargoType = cargoType;
        this.lat = lat;
        this.lng = lng;
        this.demandKg = demandKg;
        this.cargoValueUsd = cargoValueUsd;
        this.maxTempC = maxTempC;
        this.windowStartMin = windowStartMin;
        this.windowEndMin = windowEndMin;
        this.assignedTruckId = assignedTruckId;
        this.sequenceOrder = sequenceOrder;
        this.etaMin = etaMin;
        this.status = StopStatus.PENDING;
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

    public String getCargoType() {
        return cargoType;
    }

    public void setCargoType(String cargoType) {
        this.cargoType = cargoType;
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

    public int getDemandKg() {
        return demandKg;
    }

    public void setDemandKg(int demandKg) {
        this.demandKg = demandKg;
    }

    public double getCargoValueUsd() {
        return cargoValueUsd;
    }

    public void setCargoValueUsd(double cargoValueUsd) {
        this.cargoValueUsd = cargoValueUsd;
    }

    public double getMaxTempC() {
        return maxTempC;
    }

    public void setMaxTempC(double maxTempC) {
        this.maxTempC = maxTempC;
    }

    public int getWindowStartMin() {
        return windowStartMin;
    }

    public void setWindowStartMin(int windowStartMin) {
        this.windowStartMin = windowStartMin;
    }

    public int getWindowEndMin() {
        return windowEndMin;
    }

    public void setWindowEndMin(int windowEndMin) {
        this.windowEndMin = windowEndMin;
    }

    public String getAssignedTruckId() {
        return assignedTruckId;
    }

    public void setAssignedTruckId(String assignedTruckId) {
        this.assignedTruckId = assignedTruckId;
    }

    public int getSequenceOrder() {
        return sequenceOrder;
    }

    public void setSequenceOrder(int sequenceOrder) {
        this.sequenceOrder = sequenceOrder;
    }

    public double getEtaMin() {
        return etaMin;
    }

    public void setEtaMin(double etaMin) {
        this.etaMin = etaMin;
    }

    public StopStatus getStatus() {
        return status;
    }

    public void setStatus(StopStatus status) {
        this.status = status;
    }
}
