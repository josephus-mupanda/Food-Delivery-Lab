package com.fooddelivery.order.repository;

import com.fooddelivery.order.model.Order;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderRepository extends JpaRepository<Order, Long> {

    List<Order> findByCustomerIdOrderByCreatedAtDesc(Long customerId);

    List<Order> findByRestaurantIdOrderByCreatedAtDesc(Long restaurantId);

    /** In the monolith this was a join over restaurants and customers; now the owner id is stored on the order. */
    List<Order> findByRestaurantOwnerIdOrderByCreatedAtDesc(Long restaurantOwnerId);
}
