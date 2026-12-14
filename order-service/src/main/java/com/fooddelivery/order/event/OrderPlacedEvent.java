package com.fooddelivery.order.event;

import java.math.BigDecimal;

/** Published to RabbitMQ when an order is placed. The Delivery Service creates the delivery from it. */
public record OrderPlacedEvent(
        Long orderId,
        Long customerId,
        Long restaurantId,
        BigDecimal totalAmount
) {
}
