package com.fooddelivery.order.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;

/**
 * REST client for the Restaurant Service (Eureka name "restaurant-service").
 * Uses the public GET endpoints of that service. Protected by a circuit breaker with a fallback.
 */
@FeignClient(name = "restaurant-service", fallbackFactory = RestaurantClientFallbackFactory.class)
public interface RestaurantClient {

    @GetMapping("/api/restaurants/{id}")
    RestaurantDto getRestaurant(@PathVariable("id") Long id);

    /** The whole menu of the restaurant, used to validate the items and read their current prices. */
    @GetMapping("/api/restaurants/{id}/menu")
    List<MenuItemDto> getMenu(@PathVariable("id") Long restaurantId);
}
