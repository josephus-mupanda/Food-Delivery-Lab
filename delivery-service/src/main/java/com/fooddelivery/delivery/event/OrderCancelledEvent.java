package com.fooddelivery.delivery.event;

/** Received from the Order Service when a customer cancels an order. */
public record OrderCancelledEvent(
        Long orderId,
        Long customerId
) {
}
