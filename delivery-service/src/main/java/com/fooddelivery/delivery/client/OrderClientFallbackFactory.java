package com.fooddelivery.delivery.client;

import com.fooddelivery.delivery.exception.ResourceNotFoundException;
import com.fooddelivery.delivery.exception.ServiceUnavailableException;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

/**
 * Called by the circuit breaker when a call to the Order Service fails, or when the circuit is OPEN.
 * We cannot build a delivery without the order, so we throw a clear exception.
 * When this happens while handling an OrderPlacedEvent, RabbitMQ retries the message
 * and finally moves it to the dead letter queue (see RabbitConfig).
 */
@Slf4j
@Component
public class OrderClientFallbackFactory implements FallbackFactory<OrderClient> {

    @Override
    public OrderClient create(Throwable cause) {
        return new OrderClient() {
            @Override
            public OrderDto getOrder(Long id) {
                if (cause instanceof FeignException.NotFound) {
                    throw new ResourceNotFoundException("Order not found with id " + id);
                }
                log.warn("Order Service call failed: {}", cause.toString());
                throw new ServiceUnavailableException("Order Service is unavailable. Please try again later.");
            }
        };
    }
}
