package com.fooddelivery.order.event;

/** Published to RabbitMQ when a customer cancels an order. The Delivery Service cancels the delivery. */
public record OrderCancelledEvent(
        Long orderId,
        Long customerId
) {
}
