package com.fooddelivery.delivery.service;

import com.fooddelivery.delivery.client.OrderDto;
import com.fooddelivery.delivery.model.Delivery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Stand-in for an email / SMS / push provider. Messages are only logged, after a simulated delay.
 *
 * In the monolith these slow calls ran INSIDE the "place order" HTTP request, so the customer waited for them.
 * Now they run in the Delivery Service while it handles the RabbitMQ events, so the order response is not slowed down.
 */
@Slf4j
@Service
public class NotificationService {

    private final long simulatedDelayMs;

    public NotificationService(@Value("${app.notification.simulated-delay-ms:0}") long simulatedDelayMs) {
        this.simulatedDelayMs = simulatedDelayMs;
    }

    public void sendOrderConfirmation(OrderDto order) {
        send("customer #" + order.customerId(), "Order #%d confirmed. Total: %s. We'll keep you posted!"
                .formatted(order.id(), order.totalAmount()));
        send("restaurant owner #" + order.restaurantOwnerId(), "New order #%d for %s"
                .formatted(order.id(), order.restaurantName()));
    }

    public void notifyDriverAssigned(Delivery delivery) {
        send("driver #" + delivery.getDriverId(), "New delivery #%d: pick up at %s, drop off at %s"
                .formatted(delivery.getId(), delivery.getPickupAddress(), delivery.getDeliveryAddress()));
    }

    public void sendDeliveryStatusUpdate(Delivery delivery) {
        send("customer #" + delivery.getCustomerId(), "Delivery for order #%d is now %s"
                .formatted(delivery.getOrderId(), delivery.getStatus()));
    }

    public void sendOrderCancelled(Delivery delivery) {
        send("customer #" + delivery.getCustomerId(), "Order #%d has been cancelled".formatted(delivery.getOrderId()));
        send("restaurant owner #" + delivery.getRestaurantOwnerId(),
                "Order #%d was cancelled".formatted(delivery.getOrderId()));
    }

    private void send(String recipient, String message) {
        if (simulatedDelayMs > 0) {
            try {
                Thread.sleep(simulatedDelayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        log.info("[NOTIFICATION] to={} :: {}", recipient, message);
    }
}
