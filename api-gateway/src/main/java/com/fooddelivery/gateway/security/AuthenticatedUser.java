package com.fooddelivery.gateway.security;

/** The user described by a valid JWT. */
public record AuthenticatedUser(Long id, String username, String role) {
}
