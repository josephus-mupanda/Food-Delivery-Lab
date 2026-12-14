package com.fooddelivery.delivery.event;

import com.fooddelivery.delivery.config.RabbitConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends DeliveryStatusUpdatedEvent to RabbitMQ, only AFTER the delivery change is committed
 * ({@code @TransactionalEventListener}), so we never announce a change that was rolled back.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeliveryEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    @TransactionalEventListener
    public void onDeliveryStatusUpdated(DeliveryStatusUpdatedEvent event) {
        try {
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.DELIVERY_STATUS_UPDATED_KEY, event);
            log.info("Published DeliveryStatusUpdatedEvent: order #{} delivery is {}", event.orderId(), event.status());
        } catch (AmqpException e) {
            log.error("Could not publish DeliveryStatusUpdatedEvent for order #{}: {}", event.orderId(), e.getMessage());
        }
    }
}
