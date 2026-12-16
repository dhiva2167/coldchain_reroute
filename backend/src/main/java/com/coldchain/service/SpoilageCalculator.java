package com.coldchain.service;

import com.coldchain.model.Truck;
import com.coldchain.model.TruckHealth;
import org.springframework.stereotype.Component;

/**
 * Plain thermal math for cold-chain cargo (no AI used here).
 */
@Component
public class SpoilageCalculator {

    /**
     * How many minutes remain before cargo temperature goes past maxTempC.
     * Returns null when cooling is working fine (temperature is steady or dropping).
     */
    public Double minutesBeforeSpoil(double currentTempC, double maxTempC, double tempSlopeCPerMin) {
        if (currentTempC >= maxTempC) {
            return 0.0;
        }
        if (tempSlopeCPerMin <= 0.01) {
            return null;
        }
        double degreesLeft = maxTempC - currentTempC;
        double minutes = degreesLeft / tempSlopeCPerMin;
        return Math.round(minutes * 10.0) / 10.0;
    }

    public TruckHealth classifyHealth(
            double currentTempC,
            double maxTempC,
            double tempSlopeCPerMin,
            int delayMinutes
    ) {
        Double minutesLeft = minutesBeforeSpoil(currentTempC, maxTempC, tempSlopeCPerMin);
        if (currentTempC >= maxTempC || (minutesLeft != null && minutesLeft <= 20.0)) {
            return TruckHealth.CRITICAL;
        }
        if (tempSlopeCPerMin > 0.05 || (minutesLeft != null && minutesLeft <= 45.0)) {
            return TruckHealth.WARNING;
        }
        if (delayMinutes >= 20) {
            return TruckHealth.DELAYED;
        }
        return TruckHealth.HEALTHY;
    }

    public void updateTruckHealth(Truck truck) {
        TruckHealth health = classifyHealth(
                truck.getCurrentTempC(),
                truck.getMaxTempC(),
                truck.getTempSlopeCPerMin(),
                truck.getDelayMinutes()
        );
        truck.setHealth(health);
    }
}
