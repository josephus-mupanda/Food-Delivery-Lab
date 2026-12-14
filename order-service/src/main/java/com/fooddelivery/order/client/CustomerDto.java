package com.fooddelivery.order.client;

/** The fields of the Customer Service response that the Order Service needs (other fields are ignored). */
public record CustomerDto(
        Long id,
        String firstName,
        String lastName,
        String deliveryAddress
) {
    public String fullName() {
        return firstName + " " + lastName;
    }
}
