package com.fooddelivery.order.client;

import com.fooddelivery.order.exception.ResourceNotFoundException;
import com.fooddelivery.order.exception.ServiceUnavailableException;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

/**
 * Called by the circuit breaker when a call to the Customer Service fails, or when the circuit is OPEN.
 * - 404 from the Customer Service: the customer really does not exist, so we return 404.
 * - Anything else (service down, timeout, circuit open): we return a clear 503 instead of hanging or a 500.
 */
@Slf4j
@Component
public class CustomerClientFallbackFactory implements FallbackFactory<CustomerClient> {

    @Override
    public CustomerClient create(Throwable cause) {
        return new CustomerClient() {
            @Override
            public CustomerDto getCustomer(Long id) {
                if (cause instanceof FeignException.NotFound) {
                    throw new ResourceNotFoundException("Customer not found with id " + id);
                }
                log.warn("Customer Service call failed: {}", cause.toString());
                throw new ServiceUnavailableException("Customer Service is unavailable. Please try again later.");
            }
        };
    }
}
