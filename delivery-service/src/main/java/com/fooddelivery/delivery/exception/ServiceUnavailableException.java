package com.fooddelivery.delivery.exception;

/** Thrown by the Feign fallbacks when another service cannot be reached. Returned to the client as 503. */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message) {
        super(message);
    }
}
