package com.fooddelivery.order.controller;

import com.fooddelivery.order.dto.OrderResponse;
import com.fooddelivery.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints used only by other microservices (not routed by the API Gateway).
 * The Delivery Service calls this to get the order details when it creates a delivery.
 */
@RestController
@RequestMapping("/internal/orders")
@RequiredArgsConstructor
public class InternalOrderController {

    private final OrderService orderService;

    @GetMapping("/{id}")
    public OrderResponse getById(@PathVariable Long id) {
        return orderService.getByIdInternal(id);
    }
}
