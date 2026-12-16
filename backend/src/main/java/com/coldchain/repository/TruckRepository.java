package com.coldchain.repository;

import com.coldchain.model.Truck;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TruckRepository extends JpaRepository<Truck, String> {
    List<Truck> findAllByOrderByIdAsc();
    Optional<Truck> findByDriverPhone(String driverPhone);
}
