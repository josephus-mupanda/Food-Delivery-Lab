package com.fooddelivery.order.client;

/** The fields of the Restaurant Service response that the Order Service needs. */
public record RestaurantDto(
        Long id,
        String name,
        String address,
        String city,
        boolean active,
        Long ownerId
) {
}
