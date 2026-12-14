package com.fooddelivery.order.client;

import com.fooddelivery.order.exception.ResourceNotFoundException;
import com.fooddelivery.order.exception.ServiceUnavailableException;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Called by the circuit breaker when a call to the Restaurant Service fails, or when the circuit is OPEN.
 * A 404 stays a 404; any other failure becomes a clear 503 "Restaurant Service is unavailable".
 */
@Slf4j
@Component
public class RestaurantClientFallbackFactory implements FallbackFactory<RestaurantClient> {

    @Override
    public RestaurantClient create(Throwable cause) {
        return new RestaurantClient() {
            @Override
            public RestaurantDto getRestaurant(Long id) {
                throw toException(cause, "Restaurant not found with id " + id);
            }

            @Override
            public List<MenuItemDto> getMenu(Long restaurantId) {
                throw toException(cause, "Restaurant not found with id " + restaurantId);
            }
        };
    }

    private RuntimeException toException(Throwable cause, String notFoundMessage) {
        if (cause instanceof FeignException.NotFound) {
            return new ResourceNotFoundException(notFoundMessage);
        }
        log.warn("Restaurant Service call failed: {}", cause.toString());
        return new ServiceUnavailableException("Restaurant Service is unavailable. Please try again later.");
    }
}
