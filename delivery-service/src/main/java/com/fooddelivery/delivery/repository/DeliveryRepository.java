package com.fooddelivery.delivery.repository;

import com.fooddelivery.delivery.model.Delivery;
import com.fooddelivery.delivery.model.DeliveryStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DeliveryRepository extends JpaRepository<Delivery, Long> {

    Optional<Delivery> findByOrderId(Long orderId);

    boolean existsByOrderId(Long orderId);

    List<Delivery> findByDriverIdOrderByCreatedAtDesc(Long driverId);

    /** In the monolith this was a join over orders and customers; now the customer id is stored here. */
    List<Delivery> findByCustomerIdOrderByCreatedAtDesc(Long customerId);

    List<Delivery> findByStatusOrderByCreatedAtDesc(DeliveryStatus status);

    long countByDriverIdAndStatusIn(Long driverId, Collection<DeliveryStatus> statuses);
}
