# Food Delivery Platform — Microservices

A food delivery backend (customers, restaurants and menus, orders, deliveries with notifications), migrated from a
Spring Boot **monolith** to **4 microservices** with their own databases, service discovery, an API gateway,
event-driven messaging and circuit breakers. Everything starts with one Docker Compose command.

```
Client ──► API Gateway :8080 (JWT · rate limit) ──► Customer :8081 · Restaurant :8082 · Order :8083 · Delivery :8084
                                                         │              │               │             │
                                                    customer_db   restaurant_db     order_db     delivery_db
Eureka :8761 (registry)      RabbitMQ :5672 (OrderPlaced / OrderCancelled / DeliveryStatusUpdated events)
```

| Document | Content |
|----------|---------|
| [docs/architecture.md](docs/architecture.md) | Diagrams: services, databases, gateway, message flows, startup order |
| [docs/api-contracts.md](docs/api-contracts.md) | Every endpoint, request and response format, error format, events |
| [docs/migration-decision-log.md](docs/migration-decision-log.md) | Why each boundary and each technical choice |
| [PHASES.md](PHASES.md) | How the work was split into phases, with the progress table |

## Tech stack

| Area | Choice |
|------|--------|
| Language / framework | Java 21, Spring Boot 3.5, Spring Cloud 2025.0 |
| Service discovery | Spring Cloud Netflix Eureka |
| API gateway | Spring Cloud Gateway (WebFlux) + Redis rate limiter |
| Service-to-service calls | OpenFeign (REST) + RabbitMQ (events) |
| Fault tolerance | Resilience4j circuit breakers with fallbacks |
| Database | PostgreSQL 16, one database per service |
| Auth | JWT (jjwt) created by the Customer Service, validated at the gateway |
| Containers | Multi-stage Dockerfiles, Docker Compose |
| Tests | JUnit 5 + Mockito unit tests, Postman collection for end-to-end |

## Repository layout

```
eureka-server/          Service registry                     :8761
api-gateway/            Single entry point                   :8080
customer-service/       Accounts, register/login, JWT        :8081  → customer_db
restaurant-service/     Restaurants and menus                :8082  → restaurant_db
order-service/          Orders                               :8083  → order_db
delivery-service/       Deliveries, drivers, notifications   :8084  → delivery_db
docker/postgres/        SQL that creates the 4 databases
docker-compose.yml      The whole system
postman/                Postman collections (microservices + the original monolith one)
docs/                   Architecture, API contracts, decision log
food-delivery-monolith/ The original monolith, kept for reference only
```

Each service is an independent Maven project (own `pom.xml`, own Maven wrapper, own `Dockerfile`).

## Prerequisites

- **Docker** with at least 4 GB of memory. This project is run with **Docker Toolbox**: Docker inside a VirtualBox
  VM whose address is **`192.168.99.100`**, so every URL in this README and in the Postman collection uses that
  address. (With Docker Desktop instead, replace `192.168.99.100` by `localhost`.)
- To run a service outside Docker or run the unit tests: **JDK 21** (Maven itself is not needed, each project has `mvnw`).

## Run the whole system with Docker

```bash
# 1. Secrets: copy the example file (and change the values if you want)
cp .env.example .env

# 2. Build and start everything
docker compose up --build
```

The first build downloads the Maven dependencies and takes a few minutes. When `api-gateway` is healthy
(`docker compose ps`), the system is ready:

| What | URL |
|------|-----|
| API (through the gateway) | http://192.168.99.100:8080 |
| Eureka dashboard (4 services + gateway registered) | http://192.168.99.100:8761 |
| RabbitMQ management UI (user/password from `.env`) | http://192.168.99.100:15672 |
| Gateway routes | http://192.168.99.100:8080/actuator/gateway/routes |
| Circuit breakers — Order Service | http://192.168.99.100:8083/actuator/circuitbreakers |
| Circuit breakers — Delivery Service | http://192.168.99.100:8084/actuator/circuitbreakers |

Stop with `docker compose down`. Reset all data with `docker compose down -v`.

### Running Docker inside a VM (Docker Toolbox / docker-machine)

The compose file also works with the older `docker-compose` 1.x used by Docker Toolbox (`docker-compose up --build`).
The Dockerfiles build with the Alpine Maven image because the Ubuntu-based one fails on that old Docker engine.
A few things differ from Docker Desktop:

1. **Give the VM enough memory.** The default VM has 1 GB; the system needs about 4 GB (each Java app is capped at a
   256 MB heap). With VirtualBox, once, while the VM is stopped:
   ```bash
   VBoxManage modifyvm default --memory 4096 --cpus 2
   VBoxManage startvm default --type headless
   ```
2. **Point the docker CLI at the VM** (Git Bash). `eval $(docker-machine env default)` does this when it works;
   otherwise set the variables by hand (the certificate folder is inside your docker-machine storage folder):
   ```bash
   export DOCKER_HOST=tcp://192.168.99.100:2376
   export DOCKER_TLS_VERIFY=1
   export DOCKER_CERT_PATH=~/.docker/machine/machines/default
   ```
3. **Start in stages** so the small VM is not overloaded by six JVMs starting at once:
   ```bash
   docker-compose up -d --build postgres rabbitmq redis eureka-server
   docker-compose up -d customer-service restaurant-service order-service delivery-service
   docker-compose up -d api-gateway
   ```
4. **All URLs use the VM's IP `192.168.99.100`** (check it with `docker-machine ip default`). The Postman
   collection and the services' default settings already use it; if your VM has another IP, change it there.
5. If RabbitMQ keeps crashing after the VM was switched off abruptly, recreate it with a fresh data volume:
   `docker-compose rm -f -s -v rabbitmq && docker-compose up -d rabbitmq`.

### Environment variables (`.env`)

| Variable | Used by | Purpose |
|----------|---------|---------|
| `DB_USERNAME`, `DB_PASSWORD` | postgres, 4 services | Database credentials |
| `DB_PORT` | postgres | Host port (change it if 5432 is taken) |
| `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | rabbitmq, order, delivery | Broker credentials |
| `JWT_SECRET` | customer-service, api-gateway | JWT signing key (≥ 32 chars). **Must be the same in both** |
| `SEED_PASSWORD` | customer-service | Password of the demo accounts |

## Demo accounts

Created on the first start (all use `SEED_PASSWORD`, `Password123!` in `.env.example`):

| Username | Role | Notes |
|----------|------|-------|
| `admin` | `ADMIN` | Can see and do everything |
| `alice`, `kofi` | `CUSTOMER` | Have a saved delivery address |
| `bob` | `RESTAURANT_OWNER` | Owns *Mama's Trattoria* and *Spice Route* (Accra) |
| `carol` | `RESTAURANT_OWNER` | Owns *Kumasi Grill House* (Kumasi) |
| `dave`, `erin` | `DRIVER` | Receive delivery assignments |

## Test it with Postman

1. Import [`postman/food-delivery-microservices.postman_collection.json`](postman/food-delivery-microservices.postman_collection.json).
2. Check the `password` collection variable matches `SEED_PASSWORD`.
3. Run folders **1 → 4** with the Collection Runner. They cover:
   register → login → browse restaurants → place order → **delivery assigned automatically (event)** →
   pick up → order becomes `OUT_FOR_DELIVERY` → deliver → order becomes `DELIVERED`; then cancellation.
4. Folder **5** is manual (fault tolerance, rate limiting): each request's description says what to do.

### Fault tolerance in 1 minute

```bash
docker compose stop restaurant-service
# POST /api/orders  →  503 "Restaurant Service is unavailable. Please try again later." (fast, no hang)
# after 5+ tries, http://192.168.99.100:8083/actuator/circuitbreakers shows the restaurant breaker OPEN
docker compose start restaurant-service

docker compose stop delivery-service
# POST /api/orders  →  201: orders can still be placed; OrderPlacedEvent waits in RabbitMQ
docker compose start delivery-service
# the waiting event is consumed and the delivery appears
```

## Run a service locally (without its container)

Start only the infrastructure in Docker, then run the service you are working on with its Maven wrapper
(the default profile connects to PostgreSQL, RabbitMQ and Eureka in the VM at `192.168.99.100`):

```bash
docker compose up -d postgres rabbitmq redis eureka-server
cd order-service
./mvnw spring-boot:run          # Windows: .\mvnw.cmd spring-boot:run
```

## Unit tests

The business rules of the Order and Delivery services are covered by fast unit tests (Feign clients mocked,
no database or broker needed):

```bash
cd order-service && ./mvnw test
cd delivery-service && ./mvnw test
```
