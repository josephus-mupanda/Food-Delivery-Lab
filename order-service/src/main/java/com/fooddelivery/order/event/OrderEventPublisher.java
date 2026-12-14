package com.fooddelivery.order.event;

import com.fooddelivery.order.config.RabbitConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends the order events to RabbitMQ.
 *
 * OrderService publishes a normal Spring event; {@code @TransactionalEventListener} runs this code only
 * AFTER the database transaction has committed. That way, when the Delivery Service receives the event and
 * calls back GET /internal/orders/{id}, the order is already saved and visible.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventPublisher {

    private final RabbitTemplate rabbitTemplate;

    @TransactionalEventListener
    public void onOrderPlaced(OrderPlacedEvent event) {
        send(RabbitConfig.ORDER_PLACED_KEY, event, event.orderId());
    }

    @TransactionalEventListener
    public void onOrderCancelled(OrderCancelledEvent event) {
        send(RabbitConfig.ORDER_CANCELLED_KEY, event, event.orderId());
    }

    private void send(String routingKey, Object event, Long orderId) {
        try {
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, routingKey, event);
            log.info("Published {} for order #{}", event.getClass().getSimpleName(), orderId);
        } catch (AmqpException e) {
            // The order is already saved: we do not fail the customer's request because the broker is down.
            // (A production system would use the "transactional outbox" pattern to resend it later.)
            log.error("Could not publish {} for order #{}: {}", event.getClass().getSimpleName(), orderId, e.getMessage());
        }
    }
}
