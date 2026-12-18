# Architecture

## 1. Overview

The monolith was split into **4 business services**, each with **its own database**, plus 2 infrastructure apps
(Eureka and the API Gateway) and 3 infrastructure containers (PostgreSQL, RabbitMQ, Redis).

```mermaid
flowchart TB
    client([Client: browser / Postman])

    subgraph edge[Entry point]
        gateway["API Gateway :8080<br/>routing · JWT filter · rate limiter"]
        redis[(Redis<br/>rate-limit buckets)]
    end

    eureka["Eureka Server :8761<br/>service registry"]

    subgraph services[Microservices]
        customer["Customer Service :8081"]
        restaurant["Restaurant Service :8082"]
        order["Order Service :8083"]
        delivery["Delivery Service :8084"]
    end

    subgraph db[PostgreSQL :5432 - one database per service]
        customerdb[(customer_db)]
        restaurantdb[(restaurant_db)]
        orderdb[(order_db)]
        deliverydb[(delivery_db)]
    end

    rabbit{{"RabbitMQ :5672<br/>exchange food-delivery.events"}}

    client -->|HTTPS + Bearer JWT| gateway
    gateway --- redis
    gateway -->|/api/customers/**| customer
    gateway -->|/api/restaurants/**| restaurant
    gateway -->|/api/orders/**| order
    gateway -->|/api/deliveries/**| delivery

    customer --> customerdb
    restaurant --> restaurantdb
    order --> orderdb
    delivery --> deliverydb

    order -. "Feign: validate customer" .-> customer
    order -. "Feign: validate restaurant, menu, prices" .-> restaurant
    delivery -. "Feign: order details" .-> order
    delivery -. "Feign: list drivers" .-> customer

    order == "OrderPlacedEvent<br/>OrderCancelledEvent" ==> rabbit
    rabbit == "OrderPlacedEvent<br/>OrderCancelledEvent" ==> delivery
    delivery == DeliveryStatusUpdatedEvent ==> rabbit
    rabbit == DeliveryStatusUpdatedEvent ==> order

    gateway -. register / discover .- eureka
    services -. register / discover .- eureka
```

Legend: **solid arrows** = client HTTP traffic, **dotted arrows** = synchronous REST calls between services
(OpenFeign + circuit breaker), **thick arrows** = asynchronous RabbitMQ events.

The same picture in plain text:

```
Client (Browser / Postman)
        │
        ▼
API Gateway (:8080)  ──  JWT auth filter  ──  Rate limiter (Redis)
    │
    ├── /api/customers/**    →  Customer Service (:8081)    →  customer_db
    ├── /api/restaurants/**  →  Restaurant Service (:8082)  →  restaurant_db
    ├── /api/orders/**       →  Order Service (:8083)       →  order_db
    └── /api/deliveries/**   →  Delivery Service (:8084)    →  delivery_db

Eureka Server (:8761)  ──  Service registry (every app registers; lb://<name> is resolved here)
RabbitMQ (:5672)       ──  Event bus (topic exchange "food-delivery.events")
                              OrderPlacedEvent            Order    → Delivery
                              OrderCancelledEvent         Order    → Delivery
                              DeliveryStatusUpdatedEvent  Delivery → Order
```

## 2. Components

| Component | Port | Responsibility | Talks to |
|-----------|------|----------------|----------|
| **API Gateway** | 8080 | Single entry point. Routes `/api/**` to the services, validates the JWT, adds `X-User-*` headers, rate limits order placement and login | Eureka, Redis, all services |
| **Eureka Server** | 8761 | Service registry. Every app registers by name (`customer-service`, ...) | — |
| **Customer Service** | 8081 | Accounts, register / login, **creates the JWT** | `customer_db` |
| **Restaurant Service** | 8082 | Restaurants and menus | `restaurant_db` |
| **Order Service** | 8083 | Places orders, restaurant-side status (CONFIRMED, PREPARING, READY_FOR_PICKUP), cancel | `order_db`, Customer + Restaurant (Feign), RabbitMQ |
| **Delivery Service** | 8084 | Creates deliveries, assigns drivers, driver-side status (PICKED_UP, DELIVERED), sends notifications | `delivery_db`, Order + Customer (Feign), RabbitMQ |
| **PostgreSQL** | 5432 | One server, four separate databases | — |
| **RabbitMQ** | 5672 / 15672 | Event bus; UI at `http://192.168.99.100:15672` | — |
| **Redis** | 6379 (inside the Docker network only) | Token buckets of the gateway rate limiter | — |

## 3. How a request is authenticated

```mermaid
sequenceDiagram
    participant C as Client
    participant G as API Gateway
    participant S as Any service

    C->>G: POST /api/customers/login (public)
    G->>S: forwarded to Customer Service
    S-->>C: { token: "eyJ..." }  (signed with JWT_SECRET)

    C->>G: GET /api/orders/my<br/>Authorization: Bearer eyJ...
    Note over G: JwtAuthenticationFilter<br/>1. remove client X-User-* headers<br/>2. verify signature + expiry<br/>3. add X-User-Id / X-User-Name / X-User-Role
    G->>S: GET /api/orders/my + X-User-* headers
    Note over S: HeaderAuthenticationFilter rebuilds the user,<br/>@PreAuthorize role checks run as in the monolith
    S-->>C: 200 [...]
```

Without a valid token, the gateway answers **401** itself, except for the public endpoints
(`POST /api/customers/register`, `POST /api/customers/login`, `GET /api/restaurants/**`).

## 4. Main flow: place an order → delivery assigned → delivered

```mermaid
sequenceDiagram
    autonumber
    participant C as Customer
    participant G as Gateway
    participant O as Order Service
    participant CU as Customer Service
    participant R as Restaurant Service
    participant MQ as RabbitMQ
    participant D as Delivery Service

    C->>G: POST /api/orders
    G->>O: + X-User-* headers
    O->>CU: GET /internal/customers/{id} (Feign)
    O->>R: GET /api/restaurants/{id} (Feign)
    O->>R: GET /api/restaurants/{id}/menu (Feign)
    O->>O: save order (PLACED) in order_db
    O-->>C: 201 Created (does not wait for the delivery)
    O-)MQ: OrderPlacedEvent (after commit)
    MQ-)D: OrderPlacedEvent
    D->>O: GET /internal/orders/{id} (Feign)
    D->>CU: GET /internal/customers/drivers (Feign)
    D->>D: save delivery (ASSIGNED) + notifications
    D-)MQ: DeliveryStatusUpdatedEvent (ASSIGNED)
    MQ-)O: store deliveryId + driverId on the order

    Note over C,D: later, the driver: PATCH /api/deliveries/{id}/status
    D-)MQ: DeliveryStatusUpdatedEvent (PICKED_UP / DELIVERED)
    MQ-)O: order → OUT_FOR_DELIVERY / DELIVERED
```

Compared with the monolith, the customer's `POST /api/orders` no longer waits for the delivery creation
and the (slow) notifications: they happen in the Delivery Service after the response is sent.

## 5. RabbitMQ topology

| Exchange | Type | Routing key | Queue (consumer) | Dead letter queue |
|----------|------|-------------|------------------|-------------------|
| `food-delivery.events` | topic | `order.placed` | `delivery-service.order-placed` | `delivery-service.order-placed.dlq` |
| `food-delivery.events` | topic | `order.cancelled` | `delivery-service.order-cancelled` | `delivery-service.order-cancelled.dlq` |
| `food-delivery.events` | topic | `delivery.status-updated` | `order-service.delivery-status-updated` | `order-service.delivery-status-updated.dlq` |

Each queue is declared with `x-dead-letter-exchange = food-delivery.dlx` (a direct exchange).
When a listener throws, Spring retries the message **3 times** (2 s, then 4 s apart); after the last failure the
message is rejected and RabbitMQ moves it to the `.dlq` queue, where it can be inspected in the management UI.

## 6. Fault tolerance

| Situation | What happens |
|-----------|--------------|
| Restaurant or Customer Service down while placing an order | Feign call fails → circuit breaker fallback → **503** "Restaurant Service is unavailable" (fast, no hanging). After 50 % failures over the last calls (min. 5), the breaker is **OPEN** for 10 s: calls go straight to the fallback. Then **HALF_OPEN** lets 3 test calls through. |
| Delivery Service down | Orders are still placed (**201**). `OrderPlacedEvent` waits in its queue and is processed when the Delivery Service is back. |
| Customer Service down while a delivery is created | Fallback returns an empty driver list → the delivery is still created, as **PENDING** (an admin can assign a driver later). |
| Order Service down while a delivery is created | The listener fails → 3 retries → message moved to the **dead letter queue**. |
| RabbitMQ down when an order is placed | The order is saved and returned; the publish error is logged (a transactional outbox would be the production fix). |

Circuit breaker states: `GET http://192.168.99.100:8083/actuator/circuitbreakers` (Order Service) and
`GET http://192.168.99.100:8084/actuator/circuitbreakers` (Delivery Service).

## 7. Startup order (Docker Compose)

```
postgres, rabbitmq, redis, eureka-server      (healthy first)
        ↓
customer-service, restaurant-service, order-service, delivery-service   (healthy)
        ↓
api-gateway
```

Every container has a health check (`pg_isready`, `rabbitmq-diagnostics ping`, `redis-cli ping`, or
`/actuator/health` for the Spring apps), and `depends_on: condition: service_healthy` enforces the order.
