package com.fooddelivery.delivery.event;

import java.math.BigDecimal;

/**
 * Received from the Order Service when an order is placed.
 * Each service keeps its own copy of the event class; only the JSON format has to match.
 */
public record OrderPlacedEvent(
        Long orderId,
        Long customerId,
        Long restaurantId,
        BigDecimal totalAmount
) {
}
