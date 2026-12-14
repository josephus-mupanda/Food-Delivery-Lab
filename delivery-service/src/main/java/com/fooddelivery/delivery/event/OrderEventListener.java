package com.fooddelivery.delivery.event;

import com.fooddelivery.delivery.config.RabbitConfig;
import com.fooddelivery.delivery.service.DeliveryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Receives the order events from RabbitMQ.
 * If a method throws (for example the Order Service is down), the message is retried 3 times
 * and then moved to the dead letter queue, where it can be inspected in the RabbitMQ UI.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventListener {

    private final DeliveryService deliveryService;

    @RabbitListener(queues = RabbitConfig.ORDER_PLACED_QUEUE)
    public void onOrderPlaced(OrderPlacedEvent event) {
        log.info("Received OrderPlacedEvent for order #{}", event.orderId());
        deliveryService.createDeliveryForOrder(event.orderId());
    }

    @RabbitListener(queues = RabbitConfig.ORDER_CANCELLED_QUEUE)
    public void onOrderCancelled(OrderCancelledEvent event) {
        log.info("Received OrderCancelledEvent for order #{}", event.orderId());
        deliveryService.cancelDeliveryForOrder(event.orderId());
    }
}
