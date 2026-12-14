package com.fooddelivery.order.event;

/**
 * Received from the Delivery Service when a driver is assigned, picks up or delivers an order.
 * Status is one of: ASSIGNED, PICKED_UP, DELIVERED.
 */
public record DeliveryStatusUpdatedEvent(
        Long deliveryId,
        Long orderId,
        Long driverId,
        String status
) {
}
