# Migration Decision Log

Each entry records **what** was decided when moving from the monolith to microservices, **why**, and the
**trade-off** we accepted. Entries are in the order the work was done (see `PHASES.md`).

---

## D1 — Four services, cut along the business domains

**Context.** The monolith already had four clear areas: customers, restaurants/menus, orders, deliveries/notifications.
They change for different reasons and have different load (orders are the busiest).

**Decision.** One service per area:

| Service | Owns | Why this boundary |
|---------|------|-------------------|
| Customer | `Customer` (accounts, roles, login) | Identity is used by everyone but changed only here. It also issues the JWT. |
| Restaurant | `Restaurant`, `MenuItem` | Menus are read a lot and edited by owners; they do not depend on orders. |
| Order | `Order`, `OrderItem` | The core transaction and the busiest part: it must scale on its own. |
| Delivery | `Delivery` + notifications | Delivery tracking and notifications are slow and failure-prone; isolating them means a bug there cannot block or crash ordering. |

`MenuItem` stays with `Restaurant` and `OrderItem` stays with `Order` because they are never used without their parent
(same service, so normal JPA relations are kept).

**Trade-off.** Some data that used to be one SQL join now needs a REST call or a copy (see D3).

---

## D2 — One database per service

**Context.** The monolith used one PostgreSQL database with foreign keys across domains.

**Decision.** `customer_db`, `restaurant_db`, `order_db`, `delivery_db`. Only the owning service reads or writes its
database. In Docker they are four databases on one PostgreSQL container (created by `docker/postgres/init-databases.sql`).

**Why.** A service can change its tables without breaking the others, and services stay independently deployable.
One container keeps the local setup light; moving a database to its own server later needs only a URL change.

**Trade-off.** No cross-service foreign keys and no cross-service transactions.

---

## D3 — Foreign keys become IDs, plus a copy of the few values a service shows

**Context.** `Order` had `@ManyToOne Customer` and `@ManyToOne Restaurant`; `Delivery` had `@OneToOne Order` and
`@ManyToOne Customer driver`; `Restaurant` had `@ManyToOne Customer owner`.

**Decision.**

| Entity | Monolith relation | Now |
|--------|-------------------|-----|
| `Restaurant` | `owner: Customer` | `ownerId: Long` |
| `Order` | `customer`, `restaurant` | `customerId`, `restaurantId` + copies: `customerName`, `restaurantName`, `restaurantOwnerId`, `pickupAddress` |
| `OrderItem` | `menuItem: MenuItem` | `menuItemId` + copies: `menuItemName`, `unitPrice` |
| `Delivery` | `order`, `driver` | `orderId`, `driverId` + copies: `customerId`, `customerName`, `restaurantName`, `restaurantOwnerId` |

The copies are taken **when the order (or delivery) is created**.

**Why.** Without the copies, showing an order or checking "is this the restaurant owner?" would need a REST call to
another service every time, so a read would fail whenever that service is down. An order should also keep the names
and prices as they were when it was placed (the monolith already did this for `unitPrice`).

**Trade-off.** If a restaurant is renamed, old orders keep the old name. For an order history that is the desired behaviour.

---

## D4 — Synchronous REST (OpenFeign) only where the answer is needed right now

**Decision.** Feign clients:

| Caller | Callee | Why it must be synchronous |
|--------|--------|----------------------------|
| Order | Customer `GET /internal/customers/{id}` | Must reject the order immediately if the customer does not exist or has no address. |
| Order | Restaurant `GET /api/restaurants/{id}` and `/menu` | Must validate items and read the **current** prices before saving. The whole menu is fetched in **one** call, not one call per item. |
| Delivery | Order `GET /internal/orders/{id}` | Needs the order details to build the delivery (requirement 1.2). |
| Delivery | Customer `GET /internal/customers/drivers` | Needs the list of drivers to assign one. |

Clients use the Eureka name (`@FeignClient(name = "restaurant-service")`), never a host or port.

**`/internal/**` endpoints.** Service-to-service endpoints that clients must not use are under `/internal/**`.
The gateway only routes `/api/**`, so they cannot be reached through it.

**Trade-off.** In Docker the service ports are also published (useful for debugging and the circuit breaker
endpoint). In production only the gateway port would be exposed, or the internal calls would carry a service token.

---

## D5 — Asynchronous events (RabbitMQ) for everything that can happen later

**Context.** In the monolith, `placeOrder` created the delivery and sent 3 notifications (≈400 ms each, simulated)
**inside the HTTP request**. A slow or broken delivery module slowed down or broke ordering.

**Decision.** One topic exchange `food-delivery.events`:
- Order Service publishes `OrderPlacedEvent` / `OrderCancelledEvent`.
- Delivery Service consumes them (creates / cancels the delivery, sends the notifications) and publishes
  `DeliveryStatusUpdatedEvent` when a driver is assigned, picks up or delivers.
- Order Service consumes `DeliveryStatusUpdatedEvent` and updates its own order (`OUT_FOR_DELIVERY`, `DELIVERED`).
  In the monolith the delivery code wrote to the `orders` table directly; now only the Order Service writes to `order_db`.

**Details that matter:**
- **Publish after commit.** Events are published with `@TransactionalEventListener`, so they are only sent once the
  database transaction has committed. Otherwise the Delivery Service could receive the event and call
  `GET /internal/orders/{id}` before the order is visible.
- **Idempotent consumer.** RabbitMQ may deliver a message twice. `Delivery.orderId` is unique and the consumer skips
  an order that already has a delivery.
- **Cancelled before created.** If the cancel event is processed first, the delivery consumer sees the order is
  `CANCELLED` (it reads it through Feign) and does not create a delivery.
- **Event classes are copied, not shared.** Each service has its own `record` for the events; only the JSON format
  is the contract. A shared library would couple the services' release cycles.

**Trade-off.** Eventual consistency: right after placing an order, the delivery may not exist yet (a few hundred ms).

---

## D6 — Dead letter queues

**Decision.** Every consumer queue has `x-dead-letter-exchange = food-delivery.dlx` and its own `<queue>.dlq`.
Listener retry: 3 attempts (2 s, then 4 s back-off), then the message is rejected without requeue → moved to the DLQ.

**Why.** A message that can never succeed (e.g. the order no longer exists) must not loop forever, and must not be lost
either: it waits in the DLQ to be inspected (RabbitMQ UI) and replayed by hand.

---

## D7 — Circuit breakers (Resilience4j) on every Feign client

**Decision.** `spring.cloud.openfeign.circuitbreaker.enabled=true` wraps every Feign method in a Resilience4j breaker.
Settings (both services): window of 10 calls, minimum 5, OPEN at ≥ 50 % failures, stay OPEN 10 s, then 3 test calls
in HALF_OPEN; a call slower than 5 s counts as a failure.

Each client has a **fallback factory**:
- `404` from the other service → `ResourceNotFoundException` (404). The breaker also **ignores** `FeignException.NotFound`,
  so "restaurant 999 does not exist" never opens the circuit.
- Anything else (connection refused, timeout, circuit OPEN) → `ServiceUnavailableException` → **503** with a clear message.
- Special case: `CustomerClient.getDrivers()` in the Delivery Service returns an **empty list**, so the delivery is still
  created as `PENDING` (graceful degradation instead of failing).

States are visible at `/actuator/circuitbreakers` on the Order (8083) and Delivery (8084) services.

---

## D8 — JWT checked once, at the gateway

**Context.** In the monolith a filter in the single app checked the JWT.

**Decision.**
- The **Customer Service creates** the token (same claims as before: subject = username, `userId`, `role`).
- The **gateway validates** it in a global filter (`JwtAuthenticationFilter`), then forwards the user to the service as
  `X-User-Id`, `X-User-Name`, `X-User-Role`. Requests to non-public paths without a valid token get **401** from the gateway.
- The filter first **removes any `X-User-*` headers sent by the client**, so a client cannot pretend to be an admin.
- Each service has a small `HeaderAuthenticationFilter` that turns the headers back into the same `AuthenticatedUser`
  as in the monolith, so all `@PreAuthorize` rules and ownership checks were kept unchanged.

**Why.** Token parsing and the secret live in two places only (issuer and gateway). The services keep fine-grained
authorization (owner checks need the database, which only the service has).

**Trade-off.** Services trust the headers, so they must only be reachable through the gateway (see D4).

---

## D9 — Rate limiting with the gateway's built-in Redis rate limiter

**Decision.** `RequestRateLimiter` filter (token bucket stored in Redis) on:
- `POST /api/orders` — per user: burst 5, then 1 per second.
- `POST /api/customers/login` — per IP: burst 10, then 1 per second (slows down password guessing).

The key is chosen by one `KeyResolver`: user id when logged in, otherwise the client IP. Over the limit → **429**.

**Why Redis.** It is the standard implementation shipped with Spring Cloud Gateway (no custom code), and the counters
are shared if several gateway instances run.

---

## D10 — Service discovery with Eureka

**Decision.** A standalone Eureka Server; every app registers with `spring.application.name`. Gateway routes use
`lb://<service-name>` and Feign clients use `name = "<service-name>"`. In Docker, instances register with their
container IP (`prefer-ip-address: true`).

**Why.** No hard-coded hosts or ports; adding a second instance of a service needs no configuration change
(the client-side load balancer picks one).

---

## D11 — Docker: multi-stage builds, one compose file, health-checked startup order

**Decision.**
- Each Dockerfile has a **build stage** (`maven:3.9-eclipse-temurin-21-alpine`, dependencies downloaded in their own
  cached layer; the Alpine variant because the Ubuntu-based Maven image does not start on the old Docker 19.03 engine of
  Docker Toolbox) and a **runtime stage** (`eclipse-temurin:21-jre-alpine`, non-root user, only the jar).
- `application-docker.yml` per service: container host names (`postgres`, `rabbitmq`, `redis`, `eureka-server`).
  Secrets have **no default** in this profile; they come from environment variables that compose reads from `.env`
  (`${VAR:?}` stops with a clear error if one is missing). `.env` is git-ignored; `.env.example` documents it.
- Health checks on every container + `depends_on: condition: service_healthy`:
  infrastructure → 4 services → gateway.
- The compose file declares `version: "2.4"` so it also runs on the older `docker-compose` 1.x of Docker Toolbox
  (Docker running in a VirtualBox VM). That format supports `condition: service_healthy`; Docker Compose v2 ignores the line.
- The database init script is copied into a small `postgres` image (`docker/postgres/Dockerfile`) instead of being
  bind-mounted from the host, because mounting host files into a VM is unreliable.
- Each Java container gets `JAVA_TOOL_OPTIONS=-Xmx256m`, so the 6 JVMs fit in a ~4 GB VM.
- Redis has no host port: only the gateway uses it, inside the Docker network (and it cannot clash with another Redis
  already running on the machine).

---

## D12 — Things deliberately kept simple

| Topic | Choice | What a production system would add |
|-------|--------|-------------------------------------|
| Event publishing when RabbitMQ is down | Logged, order still saved | Transactional outbox table + relay |
| Notifications | Logged (simulated email/SMS) in the Delivery Service | A real notification service / provider |
| Internal endpoints | Not routed by the gateway | Private network only, or service-to-service tokens |
| Seed data | Restaurant owners referenced by fixed ids (bob = 4, carol = 5) from the Customer seeder | Proper provisioning |
| API docs | Markdown contracts (this repo) | OpenAPI per service |
