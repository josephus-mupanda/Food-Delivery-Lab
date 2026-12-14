package com.fooddelivery.order.client;

import java.math.BigDecimal;

/** A menu item as returned by the Restaurant Service. */
public record MenuItemDto(
        Long id,
        String name,
        BigDecimal price,
        boolean available
) {
}
