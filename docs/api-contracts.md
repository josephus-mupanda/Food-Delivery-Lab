# API Contracts

All client calls go through the **API Gateway: `http://192.168.99.100:8080`**.

- **Auth:** send `Authorization: Bearer <token>` (token from register or login). Public endpoints are marked 🌐.
- **Roles:** `CUSTOMER`, `RESTAURANT_OWNER`, `DRIVER`, `ADMIN`.
- **Content type:** `application/json` for requests and responses.
- **Internal endpoints** (`/internal/**`) are only called service-to-service with OpenFeign. The gateway does not route them.

### Error format (all services)

```json
{
  "timestamp": "2026-12-14T13:20:05.312Z",
  "status": 404,
  "error": "Not Found",
  "message": "Restaurant not found with id 999",
  "path": "/api/orders",
  "fieldErrors": null
}
```

| Status | When |
|--------|------|
| 400 | Validation failed (`fieldErrors` lists the fields), malformed JSON, business rule broken (e.g. invalid status transition) |
| 401 | No / invalid / expired token (returned by the gateway), wrong username or password |
| 403 | Logged in but not allowed (wrong role, not the owner) |
| 404 | Resource not found |
| 409 | Username or email already used |
| 429 | Rate limit reached (gateway) |
| 503 | A service this one depends on is unavailable (circuit breaker fallback) |

---

## 1. Customer Service (`customer-service`, port 8081)

| Method | Path | Auth | Description |
|--------|------|------|-------------|
| POST | `/api/customers/register` | 🌐 | Create an account (role defaults to `CUSTOMER`; `ADMIN` not allowed). Returns a token |
| POST | `/api/customers/login` | 🌐 | Log in. Returns a token. Rate limited per IP |
| GET | `/api/customers/me` | any role | My profile |
| GET | `/api/customers/{id}` | self or `ADMIN` | A profile |
| PUT | `/api/customers/{id}` | self or `ADMIN` | Update a profile |
| GET | `/api/customers` | `ADMIN` | All accounts |
| GET | `/internal/customers/{id}` | internal | Used by Order Service (customer + saved address) and Delivery Service (driver check) |
| GET | `/internal/customers/drivers` | internal | Used by Delivery Service to assign a driver |

**RegisterRequest**
```jsonc
{
  "username": "ama",               // required, 3-50 chars
  "email": "ama@example.com",      // required, valid email
  "password": "Password123!",      // required, 8-100 chars
  "firstName": "Ama",              // required
  "lastName": "Owusu",             // required
  "phone": "+233200000099",
  "deliveryAddress": "5 Ring Road, Accra",
  "city": "Accra",
  "role": "CUSTOMER"               // optional: CUSTOMER | RESTAURANT_OWNER | DRIVER
}
```

**LoginRequest** — `{ "username": "alice", "password": "Password123!" }`

**AuthResponse** (register → 201, login → 200)
```json
{
  "token": "eyJhbGciOiJIUzM4NCJ9...",
  "tokenType": "Bearer",
  "expiresInMs": 86400000,
  "customer": { "...": "CustomerResponse" }
}
```

**UpdateCustomerRequest** — `email`, `firstName`, `lastName` (required), `phone`, `deliveryAddress`, `city`.

**CustomerResponse**
```json
{
  "id": 2, "username": "alice", "email": "alice@fooddelivery.test",
  "firstName": "Alice", "lastName": "Mensah", "phone": "+233200000002",
  "deliveryAddress": "12 Oxford Street, Osu", "city": "Accra",
  "role": "CUSTOMER", "createdAt": "2026-12-14T15:19:59.78558"
}
```

---

## 2. Restaurant Service (`restaurant-service`, port 8082)

| Method | Path | Auth | Description |
|--------|------|------|-------------|
| GET | `/api/restaurants?city=&cuisine=` | 🌐 | Active restaurants, optional filters |
| GET | `/api/restaurants/{id}` | 🌐 | One restaurant (also used by Order Service via Feign) |
| GET | `/api/restaurants/{id}/menu?availableOnly=false` | 🌐 | Menu (also used by Order Service via Feign) |
| GET | `/api/restaurants/{id}/menu/{itemId}` | 🌐 | One menu item |
| POST | `/api/restaurants` | `RESTAURANT_OWNER`, `ADMIN` | Create a restaurant (owner = caller) → 201 |
| PUT | `/api/restaurants/{id}` | owner or `ADMIN` | Update a restaurant |
| POST | `/api/restaurants/{id}/menu` | owner or `ADMIN` | Add a menu item → 201 |
| PUT | `/api/restaurants/{id}/menu/{itemId}` | owner or `ADMIN` | Update a menu item |
| DELETE | `/api/restaurants/{id}/menu/{itemId}` | owner or `ADMIN` | Take an item off the menu (sets `available=false`) → 204 |

**RestaurantRequest**
```jsonc
{
  "name": "Bob's Test Kitchen",       // required
  "description": "Created from Postman",
  "cuisineType": "Fusion",            // required
  "address": "1 Liberation Road",     // required
  "city": "Accra",                    // required
  "phone": "+233300000009",
  "estimatedDeliveryMinutes": 25,     // >= 1
  "active": true                      // optional, default true
}
```

**RestaurantResponse**
```json
{
  "id": 1, "name": "Mama's Trattoria", "description": "Wood-fired pizza and fresh pasta",
  "cuisineType": "Italian", "address": "45 Cantonments Road", "city": "Accra",
  "phone": "+233300000001", "active": true, "estimatedDeliveryMinutes": 35,
  "ownerId": 4
}
```
> Change from the monolith: `ownerName` was removed (the owner lives in the Customer Service); `ownerId` stays.

**MenuItemRequest** — `name` (required), `description`, `price` (required, ≥ 0.01), `category`, `available` (optional).

**MenuItemResponse**
```json
{ "id": 1, "restaurantId": 1, "name": "Margherita Pizza", "description": "Tomato, mozzarella, basil",
  "price": 65.00, "category": "Pizza", "available": true }
```

---

## 3. Order Service (`order-service`, port 8083)

| Method | Path | Auth | Description |
|--------|------|------|-------------|
| POST | `/api/orders` | any role | Place an order → 201. Rate limited per user (burst 5, then 1/s) |
| GET | `/api/orders/my` | any role | My orders |
| GET | `/api/orders/incoming` | `RESTAURANT_OWNER`, `ADMIN` | Orders of all my restaurants |
| GET | `/api/orders/restaurant/{restaurantId}` | owner or `ADMIN` | Orders of one restaurant |
| GET | `/api/orders/{id}` | customer, restaurant owner, assigned driver, `ADMIN` | One order |
| PATCH | `/api/orders/{id}/status` | owner or `ADMIN` | Restaurant progress: `CONFIRMED` → `PREPARING` → `READY_FOR_PICKUP` |
| POST | `/api/orders/{id}/cancel` | the customer or `ADMIN` | Cancel (only while `PLACED` or `CONFIRMED`) |
| GET | `/internal/orders/{id}` | internal | Used by Delivery Service when it creates a delivery |
| GET | `/actuator/circuitbreakers` | — (direct, port 8083) | Circuit breaker states |

**PlaceOrderRequest**
```jsonc
{
  "restaurantId": 1,                                   // required
  "items": [ { "menuItemId": 1, "quantity": 2 } ],     // required, quantity 1-50
  "deliveryAddress": "5 Ring Road, Accra",             // optional: defaults to the saved profile address
  "specialInstructions": "Extra napkins please"        // optional, max 500 chars
}
```
Validation (through Feign): customer exists, restaurant exists and is active, every item is on **this** restaurant's
menu and available. Prices always come from the Restaurant Service.

**UpdateOrderStatusRequest** — `{ "status": "CONFIRMED" }`

**OrderResponse**
```jsonc
{
  "id": 1,
  "status": "PLACED",
  "customerId": 2, "customerName": "Alice Mensah",
  "restaurantId": 1, "restaurantName": "Mama's Trattoria", "restaurantOwnerId": 4,
  "pickupAddress": "45 Cantonments Road, Accra",
  "items": [
    { "menuItemId": 1, "menuItemName": "Margherita Pizza", "quantity": 2, "unitPrice": 65.00, "subtotal": 130.00 }
  ],
  "totalAmount": 130.00,
  "deliveryAddress": "12 Oxford Street, Osu",
  "specialInstructions": null,
  "deliveryId": null,          // filled in by DeliveryStatusUpdatedEvent
  "driverId": null,            // filled in by DeliveryStatusUpdatedEvent
  "createdAt": "2026-12-14T15:27:43.787346",
  "updatedAt": "2026-12-14T15:27:43.787346"
}
```
> Changes from the monolith: `deliveryStatus` and `driverName` were replaced by `deliveryId` and `driverId`
> (the order status itself shows the delivery progress); `restaurantOwnerId` and `pickupAddress` were added.

**Order status lifecycle**
```
PLACED → CONFIRMED → PREPARING → READY_FOR_PICKUP      (restaurant, PATCH /status)
       → OUT_FOR_DELIVERY → DELIVERED                   (from DeliveryStatusUpdatedEvent)
PLACED / CONFIRMED → CANCELLED                          (customer, POST /cancel)
```

---

## 4. Delivery Service (`delivery-service`, port 8084)

| Method | Path | Auth | Description |
|--------|------|------|-------------|
| GET | `/api/deliveries?status=` | `ADMIN` | All deliveries, optional status filter |
| GET | `/api/deliveries/my` | any role | Driver: assigned to me. Others: deliveries of my orders |
| GET | `/api/deliveries/order/{orderId}` | customer, restaurant owner, driver, `ADMIN` | Delivery of an order |
| GET | `/api/deliveries/{id}` | customer, restaurant owner, driver, `ADMIN` | One delivery |
| PUT | `/api/deliveries/{id}/driver` | `ADMIN` | Assign / reassign a driver (only while `PENDING` or `ASSIGNED`) |
| PATCH | `/api/deliveries/{id}/status` | assigned `DRIVER` or `ADMIN` | `ASSIGNED` → `PICKED_UP` → `DELIVERED` |
| GET | `/actuator/circuitbreakers` | — (direct, port 8084) | Circuit breaker states |

There is **no endpoint to create a delivery**: it is created automatically from `OrderPlacedEvent`.

**AssignDriverRequest** — `{ "driverId": 7 }`  
**UpdateDeliveryStatusRequest** — `{ "status": "PICKED_UP" }`

**DeliveryResponse**
```json
{
  "id": 1,
  "status": "ASSIGNED",
  "orderId": 1,
  "restaurantName": "Mama's Trattoria",
  "pickupAddress": "45 Cantonments Road, Accra",
  "customerId": 2, "customerName": "Alice Mensah",
  "deliveryAddress": "12 Oxford Street, Osu",
  "driverId": 6,
  "createdAt": "2026-12-14T15:40:30.1", "assignedAt": "2026-12-14T15:40:30.1",
  "pickedUpAt": null, "deliveredAt": null
}
```
> Change from the monolith: `orderStatus`, `orderTotal`, `customerPhone`, `driverName` and `driverPhone`
> were removed (that data belongs to other services); `driverId` stays.

**Delivery status lifecycle**
```
PENDING (no free driver) → ASSIGNED → PICKED_UP → DELIVERED
PENDING / ASSIGNED → CANCELLED   (from OrderCancelledEvent)
```

---

## 5. Events (RabbitMQ, JSON)

Exchange: `food-delivery.events` (topic).

| Event | Routing key | Producer → Consumer | Payload |
|-------|-------------|---------------------|---------|
| `OrderPlacedEvent` | `order.placed` | Order → Delivery | `{ "orderId": 1, "customerId": 2, "restaurantId": 1, "totalAmount": 130.00 }` |
| `OrderCancelledEvent` | `order.cancelled` | Order → Delivery | `{ "orderId": 1, "customerId": 2 }` |
| `DeliveryStatusUpdatedEvent` | `delivery.status-updated` | Delivery → Order | `{ "deliveryId": 1, "orderId": 1, "driverId": 6, "status": "PICKED_UP" }` (status: `ASSIGNED`, `PICKED_UP`, `DELIVERED`) |

Each service has its own copy of the event classes; only the JSON field names must match.
