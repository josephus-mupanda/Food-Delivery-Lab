package com.fooddelivery.delivery.config;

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
 * RabbitMQ setup for the Delivery Service. Spring creates these exchanges, queues and bindings on startup.
 *
 * - The Delivery Service CONSUMES "order.placed" and "order.cancelled", each from its own queue.
 * - The Delivery Service PUBLISHES "delivery.status-updated".
 * - A message that still fails after the retries is moved to the dead letter queue (queue name + ".dlq").
 */
@Configuration
public class RabbitConfig {

    public static final String EXCHANGE = "food-delivery.events";
    public static final String DEAD_LETTER_EXCHANGE = "food-delivery.dlx";

    public static final String ORDER_PLACED_KEY = "order.placed";
    public static final String ORDER_CANCELLED_KEY = "order.cancelled";
    public static final String DELIVERY_STATUS_UPDATED_KEY = "delivery.status-updated";

    public static final String ORDER_PLACED_QUEUE = "delivery-service.order-placed";
    public static final String ORDER_PLACED_DLQ = ORDER_PLACED_QUEUE + ".dlq";
    public static final String ORDER_CANCELLED_QUEUE = "delivery-service.order-cancelled";
    public static final String ORDER_CANCELLED_DLQ = ORDER_CANCELLED_QUEUE + ".dlq";

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EXCHANGE);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE);
    }

    // ---- order.placed ----

    @Bean
    public Queue orderPlacedQueue() {
        return QueueBuilder.durable(ORDER_PLACED_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(ORDER_PLACED_DLQ)
                .build();
    }

    @Bean
    public Queue orderPlacedDeadLetterQueue() {
        return QueueBuilder.durable(ORDER_PLACED_DLQ).build();
    }

    @Bean
    public Binding orderPlacedBinding() {
        return BindingBuilder.bind(orderPlacedQueue()).to(eventsExchange()).with(ORDER_PLACED_KEY);
    }

    @Bean
    public Binding orderPlacedDeadLetterBinding() {
        return BindingBuilder.bind(orderPlacedDeadLetterQueue()).to(deadLetterExchange()).with(ORDER_PLACED_DLQ);
    }

    // ---- order.cancelled ----

    @Bean
    public Queue orderCancelledQueue() {
        return QueueBuilder.durable(ORDER_CANCELLED_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(ORDER_CANCELLED_DLQ)
                .build();
    }

    @Bean
    public Queue orderCancelledDeadLetterQueue() {
        return QueueBuilder.durable(ORDER_CANCELLED_DLQ).build();
    }

    @Bean
    public Binding orderCancelledBinding() {
        return BindingBuilder.bind(orderCancelledQueue()).to(eventsExchange()).with(ORDER_CANCELLED_KEY);
    }

    @Bean
    public Binding orderCancelledDeadLetterBinding() {
        return BindingBuilder.bind(orderCancelledDeadLetterQueue()).to(deadLetterExchange()).with(ORDER_CANCELLED_DLQ);
    }

    /** Send and receive the events as JSON (uses Spring's ObjectMapper, so dates and BigDecimal work). */
    @Bean
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }
}
