package com.fooddelivery.delivery.event;

/**
 * Published to RabbitMQ when a driver is assigned, picks up or delivers an order.
 * The Order Service uses it to update the order status. Status is one of: ASSIGNED, PICKED_UP, DELIVERED.
 */
public record DeliveryStatusUpdatedEvent(
        Long deliveryId,
        Long orderId,
        Long driverId,
        String status
) {
}
