package com.fooddelivery.delivery.client;

import com.fooddelivery.delivery.exception.ResourceNotFoundException;
import com.fooddelivery.delivery.exception.ServiceUnavailableException;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Called by the circuit breaker when a call to the Customer Service fails, or when the circuit is OPEN.
 */
@Slf4j
@Component
public class CustomerClientFallbackFactory implements FallbackFactory<CustomerClient> {

    @Override
    public CustomerClient create(Throwable cause) {
        return new CustomerClient() {

            /**
             * Graceful degradation: with no driver list, the delivery is still created, just as PENDING.
             * An admin can assign a driver later.
             */
            @Override
            public List<CustomerDto> getDrivers() {
                log.warn("Customer Service call failed, no driver can be assigned now: {}", cause.toString());
                return List.of();
            }

            @Override
            public CustomerDto getCustomer(Long id) {
                if (cause instanceof FeignException.NotFound) {
                    throw new ResourceNotFoundException("Driver not found with id " + id);
                }
                log.warn("Customer Service call failed: {}", cause.toString());
                throw new ServiceUnavailableException("Customer Service is unavailable. Please try again later.");
            }
        };
    }
}
