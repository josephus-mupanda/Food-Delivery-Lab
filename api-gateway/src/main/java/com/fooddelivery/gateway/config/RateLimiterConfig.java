package com.fooddelivery.gateway.config;

import com.fooddelivery.gateway.security.JwtAuthenticationFilter;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

/**
 * The rate limiter gives each "key" its own bucket of tokens (stored in Redis).
 * This bean decides the key of a request:
 * - a logged-in user is limited per user ("user-2"), e.g. when placing orders;
 * - an anonymous caller is limited per IP address ("ip-172.18.0.1"), e.g. when trying to log in.
 */
@Configuration
public class RateLimiterConfig {

    @Bean
    public KeyResolver userOrIpKeyResolver() {
        return exchange -> {
            // This header was set by JwtAuthenticationFilter, which runs before the rate limiter.
            String userId = exchange.getRequest().getHeaders().getFirst(JwtAuthenticationFilter.USER_ID_HEADER);
            if (userId != null) {
                return Mono.just("user-" + userId);
            }
            InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
            return Mono.just("ip-" + (remote != null ? remote.getAddress().getHostAddress() : "unknown"));
        };
    }
}
