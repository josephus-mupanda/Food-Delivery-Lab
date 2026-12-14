package com.fooddelivery.delivery.security;

import com.fooddelivery.delivery.model.Role;

/** The authenticated principal, rebuilt from the JWT claims on every request. */
public record AuthenticatedUser(Long id, String username, Role role) {

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
