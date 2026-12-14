package com.fooddelivery.delivery.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * REST client for the Order Service (Eureka name "order-service").
 * Used to read the order details when a delivery is created. Protected by a circuit breaker.
 */
@FeignClient(name = "order-service", fallbackFactory = OrderClientFallbackFactory.class)
public interface OrderClient {

    @GetMapping("/internal/orders/{id}")
    OrderDto getOrder(@PathVariable("id") Long id);
}
