package com.fooddelivery.gateway.security;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

/**
 * Runs for every request that matches a route, before it is forwarded to a service.
 *
 * 1. Removes any X-User-* header sent by the client (a client must not be able to pretend to be someone else).
 * 2. If there is a valid "Authorization: Bearer <token>", adds X-User-Id, X-User-Name and X-User-Role
 *    so the service knows who is calling.
 * 3. If the path is not public and there is no valid token, answers 401 without calling the service.
 */
@Component
public class JwtAuthenticationFilter implements GlobalFilter, Ordered {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USERNAME_HEADER = "X-User-Name";
    public static final String ROLE_HEADER = "X-User-Role";

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;

    public JwtAuthenticationFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        AuthenticatedUser user = readUser(request);

        if (user == null && !isPublic(request)) {
            return unauthorized(exchange, "Authentication is required. Send a valid Bearer token.");
        }

        ServerHttpRequest forwarded = request.mutate()
                .headers(headers -> {
                    headers.remove(USER_ID_HEADER);
                    headers.remove(USERNAME_HEADER);
                    headers.remove(ROLE_HEADER);
                    if (user != null) {
                        headers.add(USER_ID_HEADER, String.valueOf(user.id()));
                        headers.add(USERNAME_HEADER, user.username());
                        headers.add(ROLE_HEADER, user.role());
                    }
                })
                .build();
        return chain.filter(exchange.mutate().request(forwarded).build());
    }

    /** Runs before the other filters (including the rate limiter, which reads X-User-Id). */
    @Override
    public int getOrder() {
        return -1;
    }

    /** The user from the Bearer token, or null if there is no token or it is not valid. */
    private AuthenticatedUser readUser(ServerHttpRequest request) {
        String header = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            return null;
        }
        return jwtService.parse(header.substring(BEARER_PREFIX.length())).orElse(null);
    }

    /** Endpoints anyone can call without logging in. */
    private boolean isPublic(ServerHttpRequest request) {
        String path = request.getPath().value();
        HttpMethod method = request.getMethod();
        if (HttpMethod.POST.equals(method)
                && (path.equals("/api/customers/register") || path.equals("/api/customers/login"))) {
            return true;
        }
        return HttpMethod.GET.equals(method) && path.startsWith("/api/restaurants");
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = """
                {"status":401,"error":"Unauthorized","message":"%s","path":"%s"}"""
                .formatted(message, exchange.getRequest().getPath().value());
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}
