package com.fooddelivery.delivery.dto;

import com.fooddelivery.delivery.model.Delivery;
import com.fooddelivery.delivery.model.DeliveryStatus;

import java.time.LocalDateTime;

public record DeliveryResponse(
        Long id,
        DeliveryStatus status,
        Long orderId,
        String restaurantName,
        String pickupAddress,
        Long customerId,
        String customerName,
        String deliveryAddress,
        Long driverId,
        LocalDateTime createdAt,
        LocalDateTime assignedAt,
        LocalDateTime pickedUpAt,
        LocalDateTime deliveredAt
) {
    public static DeliveryResponse from(Delivery d) {
        return new DeliveryResponse(
                d.getId(),
                d.getStatus(),
                d.getOrderId(),
                d.getRestaurantName(),
                d.getPickupAddress(),
                d.getCustomerId(),
                d.getCustomerName(),
                d.getDeliveryAddress(),
                d.getDriverId(),
                d.getCreatedAt(),
                d.getAssignedAt(),
                d.getPickedUpAt(),
                d.getDeliveredAt());
    }
}
