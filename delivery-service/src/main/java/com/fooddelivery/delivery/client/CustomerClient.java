package com.fooddelivery.delivery.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;

/**
 * REST client for the Customer Service (Eureka name "customer-service").
 * Drivers are customer accounts with the DRIVER role. Protected by a circuit breaker.
 */
@FeignClient(name = "customer-service", fallbackFactory = CustomerClientFallbackFactory.class)
public interface CustomerClient {

    @GetMapping("/internal/customers/drivers")
    List<CustomerDto> getDrivers();

    @GetMapping("/internal/customers/{id}")
    CustomerDto getCustomer(@PathVariable("id") Long id);
}
