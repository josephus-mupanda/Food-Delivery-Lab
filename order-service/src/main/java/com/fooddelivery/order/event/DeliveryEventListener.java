package com.fooddelivery.order.event;

import com.fooddelivery.order.config.RabbitConfig;
import com.fooddelivery.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Receives the DeliveryStatusUpdatedEvent from the Delivery Service and updates the order.
 * If this method throws, the message is retried and finally moved to the dead letter queue.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeliveryEventListener {

    private final OrderService orderService;

    @RabbitListener(queues = RabbitConfig.DELIVERY_STATUS_QUEUE)
    public void onDeliveryStatusUpdated(DeliveryStatusUpdatedEvent event) {
        log.info("Received DeliveryStatusUpdatedEvent: order #{} delivery is {}", event.orderId(), event.status());
        orderService.applyDeliveryStatusUpdate(event);
    }
}
