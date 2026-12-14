package com.fooddelivery.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Single entry point for clients (port 8080).
 * Routes are defined in application.yml; JWT checking is in {@code JwtAuthenticationFilter};
 * the rate limiter key is defined in {@code RateLimiterConfig}.
 */
@SpringBootApplication
public class ApiGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
