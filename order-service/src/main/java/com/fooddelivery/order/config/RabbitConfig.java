package com.fooddelivery.order.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ setup for the Order Service. Spring creates these exchanges, queues and bindings on startup.
 *
 * - All events go to one topic exchange, "food-delivery.events", with a routing key per event type.
 * - The Order Service PUBLISHES "order.placed" and "order.cancelled".
 * - The Order Service CONSUMES "delivery.status-updated" from its own queue.
 * - A message that still fails after the retries is moved to the dead letter queue (queue name + ".dlq").
 */
@Configuration
public class RabbitConfig {

    public static final String EXCHANGE = "food-delivery.events";
    public static final String DEAD_LETTER_EXCHANGE = "food-delivery.dlx";

    public static final String ORDER_PLACED_KEY = "order.placed";
    public static final String ORDER_CANCELLED_KEY = "order.cancelled";
    public static final String DELIVERY_STATUS_UPDATED_KEY = "delivery.status-updated";

    public static final String DELIVERY_STATUS_QUEUE = "order-service.delivery-status-updated";
    public static final String DELIVERY_STATUS_DLQ = DELIVERY_STATUS_QUEUE + ".dlq";

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EXCHANGE);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE);
    }

    /** Rejected messages from this queue go to the dead letter exchange, with the DLQ name as routing key. */
    @Bean
    public Queue deliveryStatusQueue() {
        return QueueBuilder.durable(DELIVERY_STATUS_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(DELIVERY_STATUS_DLQ)
                .build();
    }

    @Bean
    public Queue deliveryStatusDeadLetterQueue() {
        return QueueBuilder.durable(DELIVERY_STATUS_DLQ).build();
    }

    @Bean
    public Binding deliveryStatusBinding() {
        return BindingBuilder.bind(deliveryStatusQueue()).to(eventsExchange()).with(DELIVERY_STATUS_UPDATED_KEY);
    }

    @Bean
    public Binding deliveryStatusDeadLetterBinding() {
        return BindingBuilder.bind(deliveryStatusDeadLetterQueue()).to(deadLetterExchange()).with(DELIVERY_STATUS_DLQ);
    }

    /** Send and receive the events as JSON (uses Spring's ObjectMapper, so dates and BigDecimal work). */
    @Bean
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }
}
