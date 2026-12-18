# Project Phases — Monolith to Microservices

This file splits the lab ("Food Delivery Platform — Microservices in Spring Boot") into small phases.
Each phase ends with one or more commits, and the progress table below is updated as we go.

**Status legend:** ✅ Done · 🔄 In progress · ⏳ Not started

---

## Progress table

| #  | Phase                                   | Lab requirement covered | Status | Commit message (prefix) |
|----|-----------------------------------------|-------------------------|--------|-------------------------|
| 0  | Planning and repository setup           | —                       | ✅     | `docs: add phases plan` |
| 1  | Eureka Server                           | User story 3.1          | ✅     | `feat(eureka)` |
| 2  | Customer Service                        | User story 1.1          | ✅     | `feat(customer)` |
| 3  | Restaurant Service                      | User story 1.1          | ✅     | `feat(restaurant)` |
| 4  | Order Service + Feign + circuit breakers | User stories 1.1, 1.2, 4.2 | ✅  | `feat(order)` |
| 5  | Delivery Service + Feign + circuit breakers | User stories 1.1, 1.2, 4.2 | ✅ | `feat(delivery)` |
| 6  | Event-driven messaging (RabbitMQ + DLQ) | User story 4.1          | ✅     | `feat(events)` |
| 7  | API Gateway (routing, JWT, rate limit)  | User story 3.2          | ✅     | `feat(gateway)` |
| 8  | Docker (Dockerfiles, profiles, compose) | User stories 2.1, 2.2   | ✅     | `build(docker)` |
| 9  | Postman collection through the gateway  | User story 5.1          | ✅     | `test(postman)` |
| 10 | Documentation                           | User story 5.2          | ✅     | `docs` |
| 11 | End-to-end verification                 | User story 5.1          | ✅     | `fix` / `docs` |

---

## Phase details

### Phase 0 — Planning and repository setup
- [x] Read the monolith (models, repositories, services, controllers, security).
- [x] Decide the service boundaries and how data that crossed domains is replaced (see "Key decisions" below).
- [x] Point the git remote to `https://github.com/josephus-mupanda/Food-Delivery-Lab.git`.
- [x] Create this `PHASES.md`.

### Phase 1 — Eureka Server (`eureka-server`, port 8761)
- [x] New Spring Boot project with `@EnableEurekaServer`.
- [x] It does not register itself; dashboard at `http://192.168.99.100:8761`.

### Phase 2 — Customer Service (`customer-service`, port 8081, `customer_db`)
- [x] Copy `Customer`, `Role`, repository, DTOs, register/login logic from the monolith.
- [x] Issues JWT tokens on register/login (the gateway validates them later).
- [x] Reads the logged-in user from the `X-User-*` headers sent by the gateway.
- [x] Internal endpoints for other services: `GET /internal/customers/{id}`, `GET /internal/customers/drivers`.
- [x] Registers with Eureka. Seeds the demo accounts.

### Phase 3 — Restaurant Service (`restaurant-service`, port 8082, `restaurant_db`)
- [x] Copy `Restaurant`, `MenuItem`, repositories, DTOs, service, controller.
- [x] `Restaurant.owner` (a `Customer` entity) becomes `ownerId` (a plain `Long`).
- [x] Registers with Eureka. Seeds the demo restaurants and menus.

### Phase 4 — Order Service (`order-service`, port 8083, `order_db`)
- [x] `Order` keeps `customerId` / `restaurantId` instead of entity relations, plus a copy of the names it shows.
- [x] `OrderItem` keeps `menuItemId` + a copy of the name and price at order time.
- [x] OpenFeign `CustomerClient` → validate customer and delivery address.
- [x] OpenFeign `RestaurantClient` → validate restaurant, menu items and prices.
- [x] Resilience4j circuit breaker on every Feign client, with a fallback that returns a clear error (503).
- [x] Circuit breaker states visible at `/actuator/circuitbreakers`.
- [x] Internal endpoint `GET /internal/orders/{id}` for the Delivery Service.
- [x] Unit tests for the order rules (mocked Feign clients).

### Phase 5 — Delivery Service (`delivery-service`, port 8084, `delivery_db`)
- [x] `Delivery` keeps `orderId` / `driverId` instead of entity relations.
- [x] OpenFeign `OrderClient` → fetch order details when creating a delivery.
- [x] OpenFeign `CustomerClient` → list drivers / check a driver exists.
- [x] Circuit breakers + fallbacks (if Customer Service is down the delivery just stays `PENDING`).
- [x] Notifications (logged messages) move here, out of the order request.
- [x] Unit tests for the delivery rules.

### Phase 6 — Event-driven messaging with RabbitMQ
- [x] Topic exchange `food-delivery.events`.
- [x] Order Service publishes `OrderPlacedEvent` and `OrderCancelledEvent` (only after the DB commit).
- [x] Delivery Service consumes `OrderPlacedEvent` → creates the delivery and assigns a driver.
- [x] Delivery Service consumes `OrderCancelledEvent` → cancels the delivery.
- [x] Delivery Service publishes `DeliveryStatusUpdatedEvent` → Order Service updates the order status.
- [x] Retry 3 times, then send the failed message to a dead letter queue (`*.dlq`).

### Phase 7 — API Gateway (`api-gateway`, port 8080)
- [x] Spring Cloud Gateway routes `/api/customers/**`, `/api/restaurants/**`, `/api/orders/**`, `/api/deliveries/**` to `lb://<service-name>`.
- [x] Global JWT filter: public paths pass, other paths need a valid token; adds `X-User-*` headers.
- [x] Rate limiting (Redis token bucket) on order placement and login.

### Phase 8 — Docker
- [x] Multi-stage `Dockerfile` (Maven build stage + small JRE runtime stage) for each of the 6 apps.
- [x] `.dockerignore` for each app.
- [x] `application-docker.yml` for each app (container hostnames, values from environment variables).
- [x] Root `docker-compose.yml`: PostgreSQL (4 databases), RabbitMQ, Redis, Eureka, 4 services, Gateway.
- [x] Health checks + `depends_on: condition: service_healthy` for the startup order.
- [x] `.env.example` for the secrets.

### Phase 9 — Postman collection
- [x] All endpoints called through the gateway (`http://192.168.99.100:8080`).
- [x] Full flow: register → browse restaurants → place order → delivery assigned automatically → picked up → delivered.
- [x] Requests for the fault tolerance and rate limiting checks.

### Phase 10 — Documentation
- [x] `docs/architecture.md` — diagram of services, databases, gateway and message flows.
- [x] `docs/api-contracts.md` — endpoints, request and response formats per service.
- [x] `docs/migration-decision-log.md` — why each boundary and each technical choice.
- [x] `README.md` — how to run the whole system.

### Phase 11 — End-to-end verification
Already verified on a local machine, without Docker (apps started with `java -jar`, a local PostgreSQL with the 4 databases):
- [x] Unit tests pass: Order Service (6), Delivery Service (4).
- [x] All 4 services + gateway register in Eureka.
- [x] Customer Service: register/login returns a JWT; 401 without user, 403 on another user's profile.
- [x] Restaurant Service: seeded menus, owner-only updates (403 for another owner, 403 for a customer).
- [x] Order Service: order placed with prices from the Restaurant Service via Feign; 404 for an unknown restaurant.
- [x] Circuit breaker: with the Restaurant Service stopped, orders get a fast 503 and the breaker goes OPEN.
- [x] Gateway: public routes, 401 without/with a bad token, forged `X-User-*` headers ignored, `/internal/**` not routed.
- [x] Order is still saved when RabbitMQ is down (publish error logged).

Verified with Docker (Docker Toolbox VM, `docker-compose` 1.x, Docker engine 19.03), all calls through the gateway:
- [x] `docker-compose up --build` builds the 6 images; all 9 containers become healthy; all 4 services + gateway visible in Eureka.
- [x] Full flow: login → browse restaurants → place order → `OrderPlacedEvent` creates the delivery and assigns a driver →
      owner sets CONFIRMED / PREPARING / READY_FOR_PICKUP → driver sets PICKED_UP / DELIVERED →
      `DeliveryStatusUpdatedEvent` moves the order to OUT_FOR_DELIVERY / DELIVERED.
- [x] Cancellation: `OrderCancelledEvent` sets the delivery to CANCELLED.
- [x] Restaurant Service stopped: order placement returns 503 "Restaurant Service is unavailable", the breaker goes OPEN,
      other endpoints keep answering 200; after restarting it the gateway route works again by itself.
- [x] Dead letter queue: an unreadable message and an `OrderPlacedEvent` for an unknown order (retried 3 times) both end up
      in `delivery-service.order-placed.dlq`.
- [x] Rate limiting: order placement and login return 429 once the burst is used up.

---

## Key decisions (short version — full reasoning goes in `docs/migration-decision-log.md`)

| Monolith | Microservices |
|----------|---------------|
| One database with foreign keys between domains | One database per service; foreign keys become plain IDs |
| `OrderService` calls `RestaurantRepository` / `CustomerRepository` directly | Order Service calls Restaurant and Customer Services with OpenFeign |
| Delivery created synchronously inside `placeOrder` | Order Service publishes `OrderPlacedEvent`; Delivery Service creates the delivery |
| Notifications sent inside the HTTP request (slow) | Notifications sent by the Delivery Service when it handles the events |
| JWT checked by a filter in the single app | JWT checked once in the API Gateway, which forwards the user in `X-User-*` headers |
| `Delivery` changes the `Order` status directly | Delivery Service publishes `DeliveryStatusUpdatedEvent`; Order Service updates its own order |
