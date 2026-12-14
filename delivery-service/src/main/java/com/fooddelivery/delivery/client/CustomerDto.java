package com.fooddelivery.delivery.client;

import com.fooddelivery.delivery.model.Role;

/** The fields of the Customer Service response that the Delivery Service needs. */
public record CustomerDto(
        Long id,
        String firstName,
        String lastName,
        Role role
) {
}
