package com.fooddelivery.delivery.client;

import java.math.BigDecimal;

/** The fields of the Order Service response that the Delivery Service needs (other fields are ignored). */
public record OrderDto(
        Long id,
        String status,
        Long customerId,
        String customerName,
        String restaurantName,
        Long restaurantOwnerId,
        String pickupAddress,
        String deliveryAddress,
        BigDecimal totalAmount
) {
    public boolean isCancelled() {
        return "CANCELLED".equals(status);
    }
}
