package com.fooddelivery.customer.controller;

import com.fooddelivery.customer.dto.CustomerResponse;
import com.fooddelivery.customer.service.CustomerService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Endpoints used only by the other microservices (through OpenFeign), never by clients.
 * The API Gateway only routes /api/**, so /internal/** cannot be reached from outside through it.
 */
@RestController
@RequestMapping("/internal/customers")
@RequiredArgsConstructor
public class InternalCustomerController {

    private final CustomerService customerService;

    /** Used by the Order Service to check the customer exists and read the saved delivery address. */
    @GetMapping("/{id}")
    public CustomerResponse getById(@PathVariable Long id) {
        return customerService.getByIdInternal(id);
    }

    /** Used by the Delivery Service to find a driver for a new delivery. */
    @GetMapping("/drivers")
    public List<CustomerResponse> getDrivers() {
        return customerService.getDrivers();
    }
}
