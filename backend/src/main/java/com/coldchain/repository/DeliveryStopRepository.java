package com.coldchain.repository;

import com.coldchain.model.DeliveryStop;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DeliveryStopRepository extends JpaRepository<DeliveryStop, String> {
    List<DeliveryStop> findAllByOrderByAssignedTruckIdAscSequenceOrderAscIdAsc();
}
