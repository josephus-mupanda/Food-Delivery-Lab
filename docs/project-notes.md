# Project notes — how the lab requirements are implemented, and where

These notes explain the whole project in plain words, requirement by requirement, with links to the exact files.
Read them top to bottom once, then use section 4 ("requirement → file" table) as a quick lookup during the review.

---

## 1. The big picture in 6 sentences

1. The monolith was split into **4 Spring Boot services** (customer, restaurant, order, delivery). Each one has
   its **own PostgreSQL database**.
2. Every service **registers in Eureka** under a name (`order-service`, ...). Services find each other by that name,
   never by IP or port.
3. Clients call **only the API Gateway (port 8080)**. It checks the **JWT**, applies **rate limiting** (Redis) and
   forwards the request to the right service through Eureka (`lb://order-service`).
4. When a service needs data from another one **right now**, it makes a **REST call with OpenFeign**
   (for example the Order Service asks the Restaurant Service for menu prices).
   Every Feign call is protected by a **Resilience4j circuit breaker** with a fallback.
5. When something happened and the others should **react later**, the service publishes an **event to RabbitMQ**
   (`OrderPlacedEvent`, `OrderCancelledEvent`, `DeliveryStatusUpdatedEvent`). A message that keeps failing goes to
   a **dead letter queue**.
6. Everything runs in **Docker**: one multi-stage Dockerfile per app, one `docker-compose.yml` that starts
   9 containers in the right order using health checks.

```
Client (Postman)
   │  http://192.168.99.100:8080   (the Docker VM)
   ▼
API Gateway :8080 ── JWT check ── rate limit (Redis)
   ├── /api/customers/**   → customer-service   :8081 → customer_db
   ├── /api/restaurants/** → restaurant-service :8082 → restaurant_db
   ├── /api/orders/**      → order-service      :8083 → order_db
   └── /api/deliveries/**  → delivery-service   :8084 → delivery_db

Eureka :8761 (who is where)      RabbitMQ :5672 (events)      PostgreSQL :5432 (4 databases)
```

The full diagram (with the message flows) is in [architecture.md](architecture.md).

---

## 2. Follow one request: "Alice places an order"

This is the best way to understand the project. It touches almost every requirement.

| Step | What happens | Where in the code |
|------|--------------|-------------------|
| 1 | Alice logs in. The Customer Service checks the password and **creates a JWT** containing her `userId` and `role`. | [CustomerController.java:40](../customer-service/src/main/java/com/fooddelivery/customer/controller/CustomerController.java#L40), [customer JwtService.java:32](../customer-service/src/main/java/com/fooddelivery/customer/security/JwtService.java#L32) |
| 2 | Alice sends `POST /api/orders` with `Authorization: Bearer <token>` to the **gateway**. | — |
| 3 | The gateway's **JWT filter** validates the token, removes any `X-User-*` header Alice may have sent, and adds `X-User-Id`, `X-User-Name`, `X-User-Role`. No valid token → **401**, the Order Service is never called. | [JwtAuthenticationFilter.java:43](../api-gateway/src/main/java/com/fooddelivery/gateway/security/JwtAuthenticationFilter.java#L43) |
| 4 | The **rate limiter** takes one token from Alice's bucket in Redis (bucket key `user-2`). Bucket empty → **429**. | [gateway application.yml:23](../api-gateway/src/main/resources/application.yml#L23), [RateLimiterConfig.java:21](../api-gateway/src/main/java/com/fooddelivery/gateway/config/RateLimiterConfig.java#L21) |
| 5 | The route `lb://order-service` asks **Eureka** where the Order Service is, and forwards the request. | [gateway application.yml:24](../api-gateway/src/main/resources/application.yml#L24) |
| 6 | In the Order Service, `HeaderAuthenticationFilter` turns the 3 headers back into a logged-in user, so `@PreAuthorize` and `@AuthenticationPrincipal` work like in the monolith. | [HeaderAuthenticationFilter.java](../order-service/src/main/java/com/fooddelivery/order/security/HeaderAuthenticationFilter.java) |
| 7 | `OrderService.placeOrder` calls the **Customer Service** (Feign) for Alice's details and delivery address. | [OrderService.java:58](../order-service/src/main/java/com/fooddelivery/order/service/OrderService.java#L58) |
| 8 | It calls the **Restaurant Service** (Feign) for the restaurant and its menu. **Prices come from the Restaurant Service, never from the client.** | [OrderService.java:61](../order-service/src/main/java/com/fooddelivery/order/service/OrderService.java#L61), [OrderService.java:76](../order-service/src/main/java/com/fooddelivery/order/service/OrderService.java#L76) |
| 9 | The order is saved in `order_db` with **IDs + copies of the names** (no foreign keys to other databases). | [OrderService.java:79-114](../order-service/src/main/java/com/fooddelivery/order/service/OrderService.java#L79-L114) |
| 10 | An `OrderPlacedEvent` is published. `OrderEventPublisher` sends it to RabbitMQ **after the database commit**. Alice gets her **201** answer immediately: nobody waits for the delivery. | [OrderService.java:118](../order-service/src/main/java/com/fooddelivery/order/service/OrderService.java#L118), [OrderEventPublisher.java:25](../order-service/src/main/java/com/fooddelivery/order/event/OrderEventPublisher.java#L25) |
| 11 | The Delivery Service receives the event from its queue `delivery-service.order-placed`. | [OrderEventListener.java:22](../delivery-service/src/main/java/com/fooddelivery/delivery/event/OrderEventListener.java#L22) |
| 12 | It calls the **Order Service** (Feign, `GET /internal/orders/{id}`) for the order details, asks the **Customer Service** for the drivers, creates the delivery, and assigns the first free driver. | [DeliveryService.java:44](../delivery-service/src/main/java/com/fooddelivery/delivery/service/DeliveryService.java#L44) |
| 13 | It sends the notifications (logged messages) and publishes a `DeliveryStatusUpdatedEvent` (`ASSIGNED`). | [DeliveryService.java:74-77](../delivery-service/src/main/java/com/fooddelivery/delivery/service/DeliveryService.java#L74-L77) |
| 14 | Later the driver sets `PICKED_UP` then `DELIVERED`. Each change publishes a `DeliveryStatusUpdatedEvent`; the **Order Service** listens and moves the order to `OUT_FOR_DELIVERY` / `DELIVERED`. | [DeliveryService.java:141](../delivery-service/src/main/java/com/fooddelivery/delivery/service/DeliveryService.java#L141), [DeliveryEventListener.java:21](../order-service/src/main/java/com/fooddelivery/order/event/DeliveryEventListener.java#L21), [OrderService.java:204](../order-service/src/main/java/com/fooddelivery/order/service/OrderService.java#L204) |

**One sentence to remember:** *the order is checked synchronously (Feign: is the customer real, are the items and
prices real?), and everything that can happen later is asynchronous (RabbitMQ: delivery, driver, notifications).*

---

## 3. Requirement by requirement

Each part: **what was asked**, **what we did**, **where**, and **how to explain it**.

### Epic 1 — Service decomposition and database separation

#### User story 1.1 — Four independent services, one database each

| Acceptance criterion | Done how | Where |
|---|---|---|
| 4 Spring Boot projects, own `pom.xml` + main class | One folder per service, each a complete Maven project with its own Maven wrapper | [customer-service/](../customer-service/), [restaurant-service/](../restaurant-service/), [order-service/](../order-service/), [delivery-service/](../delivery-service/) |
| Own database each | `customer_db`, `restaurant_db`, `order_db`, `delivery_db`, set in each service's `application.yml` | [order application.yml:9](../order-service/src/main/resources/application.yml#L9); databases created by [init-databases.sql](../docker/postgres/init-databases.sql) |
| Foreign keys replaced by IDs and API calls | Entity relations became plain `Long` IDs (+ a copy of the names to display) | [Order.java](../order-service/src/main/java/com/fooddelivery/order/model/Order.java) (`customerId`, `restaurantId`, `restaurantOwnerId`, `driverId`...), [Restaurant.java:65](../restaurant-service/src/main/java/com/fooddelivery/restaurant/model/Restaurant.java#L65) (`ownerId`), [Delivery.java](../delivery-service/src/main/java/com/fooddelivery/delivery/model/Delivery.java) (`orderId`) |
| Own port, starts independently | 8081, 8082, 8083, 8084 (`server.port`) | each `application.yml`, line 2 |

**How to explain the boundaries.** Each service owns one business area of the monolith:

| Service | Owns | Copied from the monolith |
|---|---|---|
| Customer | accounts, roles, login, JWT creation | `Customer`, `Role`, register/login |
| Restaurant | restaurants and menus | `Restaurant`, `MenuItem` |
| Order | orders and order items, restaurant-side statuses, cancel | `Order`, `OrderItem` |
| Delivery | deliveries, drivers' work, notifications | `Delivery`, `NotificationService` |

**Why copy names into the order (`customerName`, `restaurantName`, `menuItemName`, `unitPrice`)?**
A receipt must show what was true **when the order was placed**. If the restaurant renames a dish or changes its
price tomorrow, old orders must not change. It also means displaying an order needs no call to another service.
(Decision log D3 in [migration-decision-log.md](migration-decision-log.md).)

#### User story 1.2 — REST communication with OpenFeign

| Acceptance criterion | Done how | Where |
|---|---|---|
| Order → Restaurant (validate items and prices) | `RestaurantClient.getRestaurant` + `getMenu`; every item is checked against the menu, prices are read from it | [RestaurantClient.java](../order-service/src/main/java/com/fooddelivery/order/client/RestaurantClient.java), [OrderService.java:93-111](../order-service/src/main/java/com/fooddelivery/order/service/OrderService.java#L93-L111) |
| Order → Customer (customer exists, delivery address) | `CustomerClient.getCustomer`; uses the saved address if the request has none | [order CustomerClient.java](../order-service/src/main/java/com/fooddelivery/order/client/CustomerClient.java), [OrderService.java:58-72](../order-service/src/main/java/com/fooddelivery/order/service/OrderService.java#L58-L72) |
| Delivery → Order (order details when assigning) | `OrderClient.getOrder` → `GET /internal/orders/{id}` | [OrderClient.java](../delivery-service/src/main/java/com/fooddelivery/delivery/client/OrderClient.java), [InternalOrderController.java](../order-service/src/main/java/com/fooddelivery/order/controller/InternalOrderController.java) |
| OpenFeign for all inter-service calls | `@EnableFeignClients` + `@FeignClient(name = "<eureka name>")` interfaces in each `client/` package | [OrderServiceApplication.java:9](../order-service/src/main/java/com/fooddelivery/order/OrderServiceApplication.java#L9) |
| Graceful error when a service is down | Fallback factories: 404 stays 404, anything else becomes a clear **503** | see user story 4.2 below |

**What is OpenFeign?** You write a Java interface with Spring MVC annotations; Feign generates the HTTP client.
`@FeignClient(name = "restaurant-service")` means "find `restaurant-service` in Eureka and call it".

**What are the `/internal/**` endpoints?** Endpoints made only for other services (for example
`GET /internal/customers/drivers`). The gateway has **no route** for `/internal/**`, so clients cannot reach
them through the gateway (they get 404). Inside the services they are `permitAll`
([customer SecurityConfig.java:41](../customer-service/src/main/java/com/fooddelivery/customer/config/SecurityConfig.java#L41)).

---

### Epic 2 — Containerization with Docker

#### User story 2.1 — Dockerfiles and one compose file

| Acceptance criterion | Done how | Where |
|---|---|---|
| Multi-stage Dockerfile per service | Stage 1 `maven:3.9-eclipse-temurin-21-alpine` builds the jar; stage 2 `eclipse-temurin:21-jre-alpine` only runs it, as a non-root user | [order-service/Dockerfile](../order-service/Dockerfile) (same in the 5 other apps) |
| Root `docker-compose.yml` with everything | postgres, rabbitmq, redis, eureka-server, 4 services, api-gateway | [docker-compose.yml](../docker-compose.yml) |
| One command starts the system | `docker compose up --build` (on this laptop `docker-compose up --build`, or `run-docker.cmd`) | [README.md](../README.md) |
| Health checks + correct startup order | Every container has a `healthcheck`; `depends_on: condition: service_healthy` gives the order: infrastructure → 4 services → gateway | [docker-compose.yml:90-100](../docker-compose.yml#L90-L100) (customer example), [docker-compose.yml:183-201](../docker-compose.yml#L183-L201) (gateway) |

**How to explain multi-stage.** The build stage has Maven and the full JDK (large). The runtime stage copies only
`app.jar` into a small JRE image, so the final image is much smaller and contains no build tools or source code.
`COPY pom.xml` + `dependency:go-offline` comes **before** `COPY src`, so Docker caches the downloaded
dependencies and a code change does not download them again.

**How the health checks work.** Spring Boot Actuator exposes `/actuator/health`. The healthcheck runs
`wget http://localhost:8083/actuator/health` inside the container (there, `localhost` is the container itself). Postgres uses `pg_isready`, RabbitMQ
`rabbitmq-diagnostics ping`, Redis `redis-cli ping`. A service starts only when the containers it needs are healthy.

#### User story 2.2 — Docker profile and environment variables

| Acceptance criterion | Done how | Where |
|---|---|---|
| `application-docker.yml` per service | Activated by `SPRING_PROFILES_ACTIVE: docker` in compose; overrides only what changes in Docker | [order application-docker.yml](../order-service/src/main/resources/application-docker.yml) |
| DB URL with Docker service names | `jdbc:postgresql://postgres:5432/order_db`; `rabbitmq`, `eureka-server`, `redis` as host names | [order application-docker.yml:6](../order-service/src/main/resources/application-docker.yml#L6) |
| Secrets from environment variables | `${DB_PASSWORD}`, `${JWT_SECRET}`, ... with **no default** in the docker profile. Compose reads them from `.env` (`${VAR:?}` stops with an error if one is missing) | [.env.example](../.env.example), [docker-compose.yml:86](../docker-compose.yml#L86) |
| `.dockerignore` | Excludes `target/`, IDE files, logs, the Maven wrapper | [order-service/.dockerignore](../order-service/.dockerignore) |

**Why container names work as host names:** compose puts all containers in one Docker network with a built-in DNS:
the name `postgres` resolves to the Postgres container's IP.

**About the JWT secret:** for this lab the secret `CAqTwClBaG2/4Asfkr/lqr06z/trVeFVETK92NkdlCI=` is written in
`.env.example`, `.env`, and as the local default in the two `application.yml` files that use it
([customer](../customer-service/src/main/resources/application.yml#L25) signs, [gateway](../api-gateway/src/main/resources/application.yml#L78) validates).
Both **must** have the same value. In a real project it would only live in a secret store, never in git.

---

### Epic 3 — Service discovery and API Gateway

#### User story 3.1 — Eureka

| Acceptance criterion | Done how | Where |
|---|---|---|
| Standalone Eureka Server | Spring Boot app with `@EnableEurekaServer`; it does not register itself (`register-with-eureka: false`) | [EurekaServerApplication.java:12](../eureka-server/src/main/java/com/fooddelivery/eureka/EurekaServerApplication.java#L12), [eureka application.yml:14](../eureka-server/src/main/resources/application.yml#L14) |
| All 4 services register | `spring-cloud-starter-netflix-eureka-client` + `eureka.client.service-url.defaultZone` | [order application.yml:43](../order-service/src/main/resources/application.yml#L43) |
| Dashboard on :8761 | http://192.168.99.100:8761 shows the 4 services + the gateway | — |
| Logical names, not IP:port | The registered name is `spring.application.name`; Feign (`name = "customer-service"`) and the gateway (`lb://customer-service`) use it | [order application.yml:7](../order-service/src/main/resources/application.yml#L7) |

In Docker, `prefer-ip-address: true` makes each service register its **container IP**, which the other containers can reach
([order application-docker.yml:20](../order-service/src/main/resources/application-docker.yml#L20)).

#### User story 3.2 — API Gateway

| Acceptance criterion | Done how | Where |
|---|---|---|
| Routes for the 4 path prefixes | `customers`, `restaurants`, `orders`, `deliveries` routes with `Path=/api/.../**` | [gateway application.yml:50-68](../api-gateway/src/main/resources/application.yml#L50-L68) |
| JWT validated at the gateway | `JwtAuthenticationFilter` (a `GlobalFilter`, runs for every route) + `JwtService.parse` | [JwtAuthenticationFilter.java](../api-gateway/src/main/java/com/fooddelivery/gateway/security/JwtAuthenticationFilter.java), [gateway JwtService.java](../api-gateway/src/main/java/com/fooddelivery/gateway/security/JwtService.java) |
| Load-balanced routing through Eureka | `uri: lb://order-service` | [gateway application.yml:24](../api-gateway/src/main/resources/application.yml#L24) |
| Rate limiting on busy endpoints | `RequestRateLimiter` (Redis token bucket) on **order placement** (burst 5, then 1/s, per user) and **login** (burst 10, then 1/s, per IP) | [gateway application.yml:23-48](../api-gateway/src/main/resources/application.yml#L23-L48), [RateLimiterConfig.java](../api-gateway/src/main/java/com/fooddelivery/gateway/config/RateLimiterConfig.java) |

**Public endpoints (no token needed):** `POST /api/customers/register`, `POST /api/customers/login`, and every
`GET /api/restaurants/**` (browsing the menu)
([JwtAuthenticationFilter.java:82](../api-gateway/src/main/java/com/fooddelivery/gateway/security/JwtAuthenticationFilter.java#L82)).

**Why the gateway removes `X-User-*` headers first:** otherwise a client could send `X-User-Role: ADMIN` and be
treated as an admin. Only the gateway is allowed to set these headers.

**Who creates and who checks the token:** the Customer Service **creates** it (it knows the passwords). The gateway
**checks** it with the same secret. The other services never see the JWT; they trust the headers from the gateway.

**Token bucket in one sentence:** each user has a bucket of 5 tokens, every order uses 1, 1 token comes back per
second; an empty bucket means **429 Too Many Requests**. The buckets live in Redis so several gateway instances
would share them.

**Why the order-placement route is listed first:** routes are checked top to bottom. The general
`/api/orders/**` route would also match `POST /api/orders`, so the more specific route must come before it.

---

### Epic 4 — Event-driven communication

#### User story 4.1 — RabbitMQ

| Acceptance criterion | Done how | Where |
|---|---|---|
| RabbitMQ as the broker | `spring-boot-starter-amqp`, connection in `application.yml` | [order application.yml:16](../order-service/src/main/resources/application.yml#L16) |
| Order publishes `OrderPlacedEvent`, `OrderCancelledEvent` to a **topic exchange** | Exchange `food-delivery.events`, routing keys `order.placed` and `order.cancelled` | [order RabbitConfig.java:26-38](../order-service/src/main/java/com/fooddelivery/order/config/RabbitConfig.java#L26-L38), [OrderEventPublisher.java](../order-service/src/main/java/com/fooddelivery/order/event/OrderEventPublisher.java) |
| Delivery consumes `OrderPlacedEvent` → creates the delivery | `@RabbitListener` on queue `delivery-service.order-placed` | [OrderEventListener.java:22](../delivery-service/src/main/java/com/fooddelivery/delivery/event/OrderEventListener.java#L22) |
| Delivery publishes `DeliveryStatusUpdatedEvent` (picked up / delivered) | Routing key `delivery.status-updated`; the Order Service consumes it | [DeliveryService.java:161-168](../delivery-service/src/main/java/com/fooddelivery/delivery/service/DeliveryService.java#L161-L168), [DeliveryEventPublisher.java](../delivery-service/src/main/java/com/fooddelivery/delivery/event/DeliveryEventPublisher.java), [DeliveryEventListener.java](../order-service/src/main/java/com/fooddelivery/order/event/DeliveryEventListener.java) |
| Dead letter queue | Each queue has a DLX (`food-delivery.dlx`) and a `<queue>.dlq`; 3 attempts (2 s, 4 s apart), then rejected → DLQ | [order RabbitConfig.java:46-68](../order-service/src/main/java/com/fooddelivery/order/config/RabbitConfig.java#L46-L68), [order application.yml:22-31](../order-service/src/main/resources/application.yml#L22-L31), [delivery RabbitConfig.java](../delivery-service/src/main/java/com/fooddelivery/delivery/config/RabbitConfig.java) |

**The queues**

| Queue | Bound with key | Consumed by | Dead letter queue |
|---|---|---|---|
| `delivery-service.order-placed` | `order.placed` | Delivery Service | `delivery-service.order-placed.dlq` |
| `delivery-service.order-cancelled` | `order.cancelled` | Delivery Service | `delivery-service.order-cancelled.dlq` |
| `order-service.delivery-status-updated` | `delivery.status-updated` | Order Service | `order-service.delivery-status-updated.dlq` |

**What problem this solves:** in the monolith, `placeOrder` created the delivery and sent the notifications
**inside the HTTP request**, so the customer waited for all of it, and a delivery bug broke ordering. Now the
order is saved, the event is published, and the customer gets the answer at once.

**Why publish "after commit" (`@TransactionalEventListener`)?** If the event left before the order was saved, the
Delivery Service could call `GET /internal/orders/{id}` and get a 404. Publishing after the commit guarantees the
order is already in the database.

**What if RabbitMQ is down when publishing?** The order is already saved; the error is logged and the customer
still gets 201 ([OrderEventPublisher.java:39](../order-service/src/main/java/com/fooddelivery/order/event/OrderEventPublisher.java#L39)).
A production system would add the "transactional outbox" pattern to resend it later.

**Why does the Order Service update the order itself, instead of the Delivery Service?** Only the owner of
`order_db` writes to it. In the monolith, `DeliveryService` changed the order directly in the shared database.

**Idempotency:** a message can arrive twice. `createDeliveryForOrder` first checks `existsByOrderId` and does
nothing the second time ([DeliveryService.java:46](../delivery-service/src/main/java/com/fooddelivery/delivery/service/DeliveryService.java#L46)).

**How the DLQ works, step by step:** the listener throws → Spring retries (3 attempts in total) → still failing →
the message is rejected without requeue (`default-requeue-rejected: false`) → RabbitMQ sees the queue's
dead-letter settings and moves it to `food-delivery.dlx` → which routes it to `<queue>.dlq`. You can inspect it in the
RabbitMQ UI (port 15672).

#### User story 4.2 — Circuit breakers

| Acceptance criterion | Done how | Where |
|---|---|---|
| Resilience4j on all Feign clients | `spring.cloud.openfeign.circuitbreaker.enabled: true` wraps **every** Feign method in a breaker | [order application.yml:35](../order-service/src/main/resources/application.yml#L35), delivery `application.yml` (same) |
| A fallback for each call | One `FallbackFactory` per client: 404 stays 404, any other failure → clear **503** | [RestaurantClientFallbackFactory.java](../order-service/src/main/java/com/fooddelivery/order/client/RestaurantClientFallbackFactory.java), [order CustomerClientFallbackFactory.java](../order-service/src/main/java/com/fooddelivery/order/client/CustomerClientFallbackFactory.java), [OrderClientFallbackFactory.java](../delivery-service/src/main/java/com/fooddelivery/delivery/client/OrderClientFallbackFactory.java), [delivery CustomerClientFallbackFactory.java](../delivery-service/src/main/java/com/fooddelivery/delivery/client/CustomerClientFallbackFactory.java) |
| States visible in Actuator | `/actuator/circuitbreakers` and `/actuator/circuitbreakerevents` | [order application.yml:75](../order-service/src/main/resources/application.yml#L75) |
| Orders still placed when Delivery Service is down | The Order Service **never calls** the Delivery Service: it only publishes an event. The event waits in the durable queue and is processed when the Delivery Service comes back | [OrderService.java:118](../order-service/src/main/java/com/fooddelivery/order/service/OrderService.java#L118) |

**Circuit breaker rules** ([order application.yml:51-68](../order-service/src/main/resources/application.yml#L51-L68)):
look at the last 10 calls (at least 5). If 50% or more failed, the breaker goes **OPEN** for 10 s: calls go straight
to the fallback without waiting for a timeout. Then **HALF_OPEN** lets 3 test calls through: if they succeed it goes
back to **CLOSED**, otherwise OPEN again. A 404 is ignored (a missing restaurant is not a broken service). A call
taking longer than 5 s counts as a failure.

**Graceful degradation example:** if the Customer Service is down when a delivery is created, the fallback of
`getDrivers()` returns an empty list. The delivery is still created, as `PENDING`, and an admin can assign a
driver later ([delivery CustomerClientFallbackFactory.java:28](../delivery-service/src/main/java/com/fooddelivery/delivery/client/CustomerClientFallbackFactory.java#L28)).

**Breaker names** in `/actuator/circuitbreakers` are built from the client and method:
`RestaurantClientgetRestaurantLong`, `RestaurantClientgetMenuLong`, `CustomerClientgetCustomerLong`, ...

---

### Epic 5 — Testing and documentation

#### User story 5.1 — End-to-end tests

| Acceptance criterion | Where |
|---|---|
| Postman collection, all endpoints through the gateway (48 requests in 5 folders) | [food-delivery-microservices.postman_collection.json](../postman/food-delivery-microservices.postman_collection.json) |
| Full flow register → browse → order → delivery assigned → delivered | Postman folder "3. Order flow: place -> delivery assigned (event) -> delivered" |
| Event-driven assignment (delivery appears automatically) | Postman: get the delivery by order id right after placing the order |
| Fault tolerance (stop one service → the rest keep working) | Postman folder "5. Fault tolerance and observability" + the manual steps in section 5 below |
| Unit tests (extra) | [OrderServiceTest.java](../order-service/src/test/java/com/fooddelivery/order/service/OrderServiceTest.java) (6 tests), [DeliveryServiceTest.java](../delivery-service/src/test/java/com/fooddelivery/delivery/service/DeliveryServiceTest.java) (4 tests) — Feign clients are mocked with Mockito |

What was actually run and passed (in Docker) is listed in [PHASES.md](../PHASES.md), Phase 11.

#### User story 5.2 — Documentation

| Asked | Where |
|---|---|
| Architecture diagram (services, databases, gateway, message flows) | [architecture.md](architecture.md) (Mermaid diagrams, shown by GitHub) |
| API contracts per service | [api-contracts.md](api-contracts.md) |
| Migration decision log | [migration-decision-log.md](migration-decision-log.md) (decisions D1–D12) |
| README with setup instructions | [README.md](../README.md) |

---

## 4. Quick lookup: requirement → file

| Requirement | Main file(s) |
|---|---|
| 4 services, own DB | `*/pom.xml`, `*/src/main/resources/application.yml`, [init-databases.sql](../docker/postgres/init-databases.sql) |
| IDs instead of foreign keys | [Order.java](../order-service/src/main/java/com/fooddelivery/order/model/Order.java), [Delivery.java](../delivery-service/src/main/java/com/fooddelivery/delivery/model/Delivery.java), [Restaurant.java](../restaurant-service/src/main/java/com/fooddelivery/restaurant/model/Restaurant.java) |
| Feign clients | `order-service/.../client/`, `delivery-service/.../client/` |
| Internal endpoints for Feign | [InternalCustomerController.java](../customer-service/src/main/java/com/fooddelivery/customer/controller/InternalCustomerController.java), [InternalOrderController.java](../order-service/src/main/java/com/fooddelivery/order/controller/InternalOrderController.java) |
| Circuit breakers + fallbacks | `*ClientFallbackFactory.java`, `resilience4j:` block in order/delivery `application.yml` |
| Eureka server | [eureka-server/](../eureka-server/) |
| Gateway routes + rate limits | [api-gateway application.yml](../api-gateway/src/main/resources/application.yml) |
| JWT at the gateway | [JwtAuthenticationFilter.java](../api-gateway/src/main/java/com/fooddelivery/gateway/security/JwtAuthenticationFilter.java) |
| User inside a service | `*/security/HeaderAuthenticationFilter.java`, `*/config/SecurityConfig.java` |
| RabbitMQ exchanges / queues / DLQ | `order-service/.../config/RabbitConfig.java`, `delivery-service/.../config/RabbitConfig.java` |
| Event publishing | [OrderEventPublisher.java](../order-service/src/main/java/com/fooddelivery/order/event/OrderEventPublisher.java), [DeliveryEventPublisher.java](../delivery-service/src/main/java/com/fooddelivery/delivery/event/DeliveryEventPublisher.java) |
| Event consuming | [OrderEventListener.java](../delivery-service/src/main/java/com/fooddelivery/delivery/event/OrderEventListener.java), [DeliveryEventListener.java](../order-service/src/main/java/com/fooddelivery/order/event/DeliveryEventListener.java) |
| Dockerfiles / `.dockerignore` | `*/Dockerfile`, `*/.dockerignore` |
| Docker profile | `*/src/main/resources/application-docker.yml` |
| Compose + health checks | [docker-compose.yml](../docker-compose.yml) |
| Secrets | [.env.example](../.env.example) (copy to `.env`) |
| Postman | [postman/](../postman/) |
| Docs | [docs/](.) and [README.md](../README.md) |

---

## 5. Demo script for the review (about 10 minutes)

Everything runs in the Docker VM: all URLs use `192.168.99.100`.

1. **Start:** `run-docker.cmd` (or `docker-compose up -d --build`). Show `docker-compose ps`: 9 containers, all `healthy`.
2. **Eureka:** open http://192.168.99.100:8761 → CUSTOMER-SERVICE, RESTAURANT-SERVICE, ORDER-SERVICE, DELIVERY-SERVICE, API-GATEWAY.
3. **Gateway + JWT:** in Postman call `GET /api/orders/my` without a token → **401**. Log in as `alice` (`Password123!`) → token.
4. **Full flow:** place an order as alice → **201**. Immediately `GET /api/deliveries/order/{id}` → the delivery exists, status
   `ASSIGNED`, with a driver: **created by the event, not by the order request**. Show the Delivery Service logs
   (`docker logs food-delivery_delivery-service_1`): "Received OrderPlacedEvent", notifications.
5. **Status events:** as `bob`, set the order to CONFIRMED / PREPARING / READY_FOR_PICKUP. As the driver (`dave` or `erin`)
   set the delivery to PICKED_UP → the order becomes `OUT_FOR_DELIVERY`; DELIVERED → order `DELIVERED`.
6. **Rate limit:** send `POST /api/orders` 6+ times quickly → **429**.
7. **Circuit breaker:** `docker-compose stop restaurant-service`, place an order → fast **503** "Restaurant Service is
   unavailable". Open http://192.168.99.100:8083/actuator/circuitbreakers → `RestaurantClientgetRestaurantLong` is **OPEN**.
   `GET /api/orders/my` still works. `docker-compose start restaurant-service` afterwards.
8. **Delivery Service down:** `docker-compose stop delivery-service`, place an order → still **201**. In the RabbitMQ UI
   (http://192.168.99.100:15672) the message waits in `delivery-service.order-placed`. Start the Delivery Service again → the
   delivery is created.
9. **DLQ:** in the RabbitMQ UI, publish to exchange `food-delivery.events` with routing key `order.placed` and payload
   `{"orderId":99999}` → the Delivery Service tries 3 times (logs) → the message appears in `delivery-service.order-placed.dlq`.

---

## 6. Questions a reviewer may ask (and short answers)

**Why one database per service and not one shared database?**
So each service can change its tables and be deployed without breaking the others. If two services share tables,
they are not really independent.

**How do you keep data consistent without foreign keys?**
The service that receives an ID checks it with the owner service when it matters (the Order Service checks the
restaurant and menu items through Feign before saving). Data that must not change later (names, prices) is copied.
Changes that happen later are propagated with events.

**When do you use Feign and when RabbitMQ?**
Feign when I need the answer **before** I can continue (is this price correct?). RabbitMQ when the other service only
needs to **react**, and the user should not wait for it (create the delivery, notify, update the status).

**What happens if the Restaurant Service is down?**
The Feign call fails, the fallback returns a clear 503 "Restaurant Service is unavailable". After enough failures
the breaker opens and calls fail immediately instead of waiting for a timeout. Browsing other data still works.

**What happens if the Delivery Service is down?**
Orders are still placed: the Order Service does not call it. The `OrderPlacedEvent` stays in the durable queue
and is processed when the Delivery Service starts again.

**What happens if a message can never be processed?**
3 attempts, then it goes to the `.dlq` queue, so it does not block the queue and can be inspected later.

**Why validate the JWT in the gateway and not in every service?**
One place to check security; the services stay simple. The gateway forwards the user in `X-User-*` headers and
removes any such header sent by the client.

**Can a client call a service directly and fake the headers?**
Through the gateway, no: it overwrites them. In Docker the service ports are published only to make testing and
`/actuator/circuitbreakers` easy; in production they would stay inside the private network, reachable only by the gateway.

**Why Redis for the rate limiter?**
Spring Cloud Gateway's `RedisRateLimiter` stores the token buckets in Redis, so the limit is shared if you run
several gateway instances.

**Why `version: "2.4"` in docker-compose and the Alpine Maven image?**
This laptop runs Docker in a VirtualBox VM (Docker Toolbox, docker-compose 1.24, Docker engine 19.03). Format 2.4 is
the one that supports `condition: service_healthy` there; the Ubuntu-based Maven image does not start on that old
engine. Docker Desktop works with the same files.

**Why `-Xmx256m` on every Java container?**
6 JVMs + Postgres + RabbitMQ + Redis must fit in the 4 GB VM.

---

## 7. Small glossary

| Word | Meaning here |
|---|---|
| Eureka | Phone book of services: name → address(es) |
| `lb://name` | "Load-balanced": ask Eureka for an instance of `name` |
| OpenFeign | Writes the HTTP client for you from a Java interface |
| Circuit breaker | Stops calling a failing service for a while and uses the fallback instead |
| Fallback | What to return/throw when the call fails or the breaker is open |
| Topic exchange | RabbitMQ router that sends a message to queues by routing key (`order.placed`) |
| DLX / DLQ | Dead letter exchange / queue: where rejected messages go |
| Idempotent | Processing the same message twice gives the same result as once |
| JWT | Signed token with the user's id and role; anyone with the secret can check it was not changed |
| Token bucket | Rate limiting: tokens refill at a fixed rate; a request needs a token |
| Profile (`docker`) | Extra config file `application-docker.yml` loaded only when that profile is active |
