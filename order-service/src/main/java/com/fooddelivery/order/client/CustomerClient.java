package com.fooddelivery.order.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * REST client for the Customer Service.
 * name = the Eureka name: Feign asks Eureka where "customer-service" runs, so no host or port here.
 * Every call goes through a Resilience4j circuit breaker; on failure the fallback factory is used.
 */
@FeignClient(name = "customer-service", fallbackFactory = CustomerClientFallbackFactory.class)
public interface CustomerClient {

    @GetMapping("/internal/customers/{id}")
    CustomerDto getCustomer(@PathVariable("id") Long id);
}
