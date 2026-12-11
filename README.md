# Microservices Order System

[![CI](https://github.com/karan-sahani-dev/microservices-order-system/actions/workflows/ci.yml/badge.svg)](https://github.com/karan-sahani-dev/microservices-order-system/actions/workflows/ci.yml)

A Java backend project built with independently runnable Spring Boot services.
Development follows a day-by-day approach.

## Quick Start (Docker only)

You only need Docker. The services come as ready-made images that CI
publishes to GHCR, so Java and Maven are not needed.

```bash
git clone https://github.com/karan-sahani-dev/microservices-order-system.git
cd microservices-order-system
cp .env.example .env      # then replace every change-me value in .env
docker compose up -d      # first start downloads images, ~3 minutes
docker compose ps         # wait until all services show (healthy)
```

Kafka topics, both databases, the `order_user` account and the tables are
created automatically on the first start. The gateway is at
`http://localhost:8080`; if a port is already in use on your machine, set
`GATEWAY_PORT` (or another `*_PORT`) in `.env`.

Run the demo: it places one order that is CONFIRMED and one that is
CANCELLED, then prints the notification log lines.

```bash
./scripts/demo.sh                     # Linux, macOS, Git Bash
```

```powershell
.\scripts\demo.ps1                     # Windows PowerShell
```

Stop with `docker compose down` (add `-v` to delete all data too). For a
temporary public link to your local demo, see Day 25.

## Services and Current Progress

| Service | Port | Responsibility | Current status |
|---|---|---|---|
| order-service | 8081 | Create and fetch orders | Order APIs and MySQL persistence implemented |
| inventory-service | 8082 | Manage and reserve stock | Inventory APIs, validation and error handling implemented |
| notification-service | 8083 | Send order notifications | Basic application and health endpoint implemented |

## Repository Structure

- order-service/ — Independent Maven project
- inventory-service/ — Independent Maven project
- notification-service/ — Independent Maven project

Each service has its own pom.xml, application entry point and configuration.

## Current Architecture

Each service runs as a separate application.

Business APIs follow:
Controller → Service → Repository → MySQL

- order-service owns order_db.
- inventory-service owns inventory_db.
- Both databases currently run on the same local MySQL server.
- inventory-service uses a dedicated database account restricted to inventory_db.
- Inter-service business communication is not implemented yet.

## Planned Event Flow

1. order-service creates a pending order and publishes OrderPlaced.
2. inventory-service consumes the event and reserves stock.
3. inventory-service publishes the reservation result.
4. order-service updates the order status.
5. notification-service consumes relevant events and sends notifications.

Kafka integration, API Gateway, Redis and circuit breakers are planned.

## Technology

Implemented:
- Java 17
- Spring Boot
- Spring Data JPA / Hibernate
- MySQL
- Bean Validation
- Lombok

Planned:
- Apache Kafka
- Redis
- Spring Cloud Gateway
- Resilience4j
- Docker Compose
- GitHub Actions

## APIs

| Service | Method | Endpoint | Purpose |
|---|---|---|---|
| All three services | GET | /health | Basic service health |
| order-service | POST | /api/orders | Create a pending order |
| order-service | GET | /api/orders/{id} | Fetch an order |
| inventory-service | POST | /api/inventory | Create inventory or add stock |
| inventory-service | GET | /api/inventory/{productId} | Fetch stock details |
| inventory-service | POST | /api/inventory/reserve | Reserve available stock |

## Local Setup

1. Install Java 17 and run MySQL on localhost:3306.
2. Create order_db and inventory_db.
3. Configure the database accounts referenced by each service.
4. Set these environment variables in the corresponding run configurations:
    - order-service: DB_PASSWORD
    - inventory-service: INVENTORY_DB_PASSWORD
5. Run each service's application class independently.

Database passwords must not be stored in tracked configuration files.

## Inventory Rules

Available stock = quantity - reservedQuantity.

- Adding stock increases quantity.
- Reserving stock increases reservedQuantity.
- Reservation does not decrease total quantity.
- Conditional database updates prevent reservations beyond available stock.
- MySQL upsert creates new inventory or increments existing stock.

## Inventory Error Responses

| Status | Meaning |
|---|---|
| 400 | Invalid input |
| 404 | Inventory record not found |
| 409 | Insufficient stock |

## Day 3 Verification

Verified database access isolation and ten API test scenarios,
including stock creation, fetching, reservation, validation,
missing products, stock increment and boundary conditions.

A two-request parallel reservation smoke test returned one 200 and one 409.
Final stock was total 5, reserved 4, available 1.


### Day 4 — Kafka Infrastructure and CLI Testing

- Started Apache Kafka 4.1.2 locally using Docker Compose in KRaft mode.
- Configured localhost:9092 for host clients and kafka:19092 for Docker clients.
- Added a named Docker volume for Kafka data.
- Created order-placed and inventory-reserved topics:
    - 3 partitions per topic
    - Replication factor: 1
- Published a sample order event using the console producer.
- Read the event using the inventory-demo consumer group.
- Verified independent consumption using the notification-demo consumer group.

Kafka testing currently uses CLI tools. Spring Boot producer and consumer
integration will be implemented in the following days.

This is a single-broker local setup without broker-level redundancy.

### Day 5 — Kafka Producer in Order Service

- Added Spring Boot Kafka integration.
- Created OrderPlacedEvent and OrderEventPublisher.
- Published order-placed events with order ID as the record key.
- Configured JSON serialization and acks=all.
- Added bounded acknowledgement waiting and metadata/buffer blocking timeout.

Verified:
- POST /api/orders returned 201 with PENDING status.
- CLI consumer received matching order ID, key and event data.
- GET /api/orders/3 returned the saved order.
- Kafka-down request returned 500; SQL verification found no test order.
- Service remained UP and publishing recovered after Kafka restart.

Known limitation:
MySQL commit and Kafka publishing are not atomic. A timeout can leave
delivery uncertain. Transactional outbox is planned for reliable delivery.
Inventory consumer integration is pending.

### Day 6 — Kafka Consumer and Inventory Reservation

- Consumed order-placed events using @KafkaListener.
- Mapped JSON payloads to local event objects and validated inputs.
- Added inventory_reservations with order_id as the primary key.
- Reserved stock and saved the reservation in one MySQL transaction.
- Added duplicate detection and conflicting-payload checks.
- Published inventory-reserved events after reservation commit.
- Configured record acknowledgements and a 2-second retry backoff.

Verified:
- Retained order events were consumed and stock was reserved.
- Inventory downtime did not stop order-service.
- Order 6 was processed after inventory-service restarted.
- Order 7 requested 86 units with only 85 available:
  stock stayed unchanged and no reservation row persisted.
- After adding 1 unit, retry succeeded and published the result.
- Final product 101 stock: total 109, reserved 109, available 0.

Limitations:
- Unlimited retries are a local learning policy; permanent failures
  can delay further consumption. Rejection events/DLT are pending.
- Reservation results can be published more than once.
- MySQL, Kafka publishing and offset commits are not atomic.
- Order confirmation consumer and transactional outbox are pending.

### Day 7 — Week 1 Review

- Verified order creation → OrderPlaced → stock reservation → InventoryReserved.
- Created order 8 for product 303 with quantity 2.
- Replayed the same OrderPlaced event using Kafka key 8.
- Verified stock remained: total 10, reserved 2, available 8.
- Verified exactly one reservation row exists for order 8.
- InventoryReserved was published again on replay; downstream consumers must handle duplicates.
- Orders remain PENDING; order confirmation is not implemented yet.

### Day 8 — Notification Service

- Added Kafka consumers for order-placed and inventory-reserved.
- Used an independent notification-service consumer group.
- Added JSON event mapping and explicit Bean Validation.
- Simulated notifications through console logs.
- Verified both notifications for order 9.
- Created order 10 while notification-service was stopped.
- Verified both notifications for order 10 after restart.

Known limitations:
- Console simulation only; no real email/SMS delivery.
- Duplicate events or retries can repeat notifications.
- No ordering guarantee across the two topics.
- Unlimited retries can block progress on invalid events; bounded retries and DLT are pending.
- Order confirmation is not implemented; orders remain PENDING.

### Day 9 — API Gateway

- Added api-gateway using Spring Cloud Gateway Server WebFlux on port 8080.
- Routed /api/orders and /api/orders/** to order-service on port 8081.
- Routed /api/inventory and /api/inventory/** to inventory-service on port 8082.
- Preserved request paths; backend services retain their business logic.
- Made destination URLs configurable through ORDER_SERVICE_URL and INVENTORY_SERVICE_URL.

Manual verification:
- Inventory GET through gateway returned 200.
- Order GET through gateway returned 200.
- Order POST through gateway returned 201 and created order 11.
- Product 303 stock changed from reserved 5 / available 5 to reserved 6 / available 4.
- With inventory-service stopped, inventory GET returned 500 while order GET still returned 200.
- Inventory route recovered after inventory-service restarted without restarting the gateway.

Known limitations:
- No gateway authentication, circuit breaker, or custom backend-error mapping yet.
- Backend ports remain directly accessible in the local setup.

### Day 10 — Circuit Breaker

- Added Resilience4j circuit breaker to the gateway inventory route.
- Configured a 10-call sliding window, minimum 5 calls, and 50% failure threshold.
- Configured a 10-second OPEN wait, 2 HALF_OPEN trial calls, and a 3-second timeout.
- Added a fallback returning HTTP 503 with a clear inventory-unavailable message.
- Added circuit-breaker state-transition logging.

Manual testing:
- Healthy inventory request returned 200.
- Requests while inventory-service was stopped returned the 503 fallback.
- Observed CLOSED_TO_OPEN.
- Restarted inventory-service without restarting the gateway.
- Observed OPEN_TO_HALF_OPEN and HALF_OPEN_TO_CLOSED during recovery.

Notes:
- A 503 fallback does not indicate zero stock.
- Fallback responses alone do not prove the circuit is OPEN.
- Circuit breaker protects gateway HTTP calls; Kafka processing is separate.

## Day 11 — Synchronous Inventory Lookup

Added a WebClient-based inventory lookup in order-service.

### Endpoint

GET /api/orders/inventory/{productId}

- Direct access: http://localhost:8081/api/orders/inventory/303
- Gateway access: http://localhost:8080/api/orders/inventory/303

The gateway routes the request to order-service, which calls
inventory-service directly over HTTP.

### Configuration

- Inventory URL: INVENTORY_SERVICE_URL, default http://localhost:8082
- Request timeout: app.inventory.request-timeout-seconds=3

### Manual Tests

| Scenario | Result |
|----------|--------|
| Existing product | 200 OK |
| Missing product | 404 Not Found |
| Invalid product ID (0) | 400 Bad Request |
| Inventory-service stopped | 503 Service Unavailable |
| Recovery after inventory restart | 200 OK |
| Lookup through API Gateway | 200 OK |
| Delayed response using debugger breakpoint | 503 after approximately 3 seconds |
| Recovery after removing breakpoint and resuming | 200 OK |

### Design Notes

- Lookup is read-only and does not reserve stock.
- Available stock is a snapshot, not a reservation guarantee.
- Existing Kafka-based order creation remains unchanged.
- WebClient uses block() in the MVC application, so the calling
  request thread waits for the result within the configured timeout.
- The gateway inventory-route circuit breaker does not protect
  order-service's direct WebClient call.

## Day 12 — Redis Inventory Caching

Added cache-aside caching to inventory-service using Spring Cache
and Redis.

### Implementation

- Cache name: inventory-stock
- Cache key example: inventory-stock::303
- Cached value: InventoryResponse DTO serialized as JSON
- TTL: 5 minutes
- Cache hit: returns the cached DTO without an inventory database lookup
- Cache miss: reads MySQL and populates Redis
- Successful stock additions and reservations evict the product's cache entry
- Transaction-aware cache eviction is deferred until successful commit
- Failed reservations preserve the existing cache entry

### Manual Verification

| Scenario | Observed result |
|----------|-----------------|
| Redis connectivity | PONG |
| Cache population | Stock JSON present in Redis |
| Cache hit | 200 OK without a new inventory SELECT |
| Stock addition | Cache entry removed; next GET loaded updated stock |
| REST reservation | Cache entry removed; updated stock returned |
| Insufficient stock | 409 Conflict; cached stock unchanged |
| Kafka reservation | Cache key changed from present to absent; fresh stock returned |
| TTL expiry | TTL counted down, then returned -2 |
| Reload after expiry | Fresh JSON cached with a new TTL |

### Configuration

- REDIS_HOST: defaults to localhost
- REDIS_PORT: defaults to 6379
- spring.cache.redis.time-to-live=5m
- Redis connection and command timeouts: 2 seconds

### Limitations

MySQL remains the source of truth, and reservations use the atomic
database update. Cached availability is a snapshot and does not
guarantee reservation success.

Transaction-aware caching does not make MySQL and Redis atomic.
Concurrent reads and cache failures can still cause stale data.
Automatic fallback to MySQL when Redis is unavailable is not implemented.

## Day 13 — Order Outcomes Through Kafka

Orders start as PENDING. Inventory processing publishes an outcome
that updates the order asynchronously.

| Inventory outcome | Order status |
|---|---|
| Stock reserved | CONFIRMED |
| Insufficient stock | CANCELLED |
| Product not found | CANCELLED |
| Inventory service unavailable | PENDING until processing resumes |

### Implementation

- Inventory outcomes are persisted as RESERVED or REJECTED.
- Rejection reasons: INSUFFICIENT_STOCK and PRODUCT_NOT_FOUND.
- Stock reservation and inventory outcome share one MySQL transaction.
- Replayed events reuse the saved outcome without reserving stock again.
- Order updates validate event details and acquire a database row lock.
- Repeated matching outcomes leave the final order status unchanged.
- Conflicting outcomes are rejected.

### Kafka Setup

The inventory-rejected topic requires 3 partitions and replication
factor 1 for the local single-broker setup.

Create it from the project root:

    docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:19092 --create --if-not-exists --topic inventory-rejected --partitions 3 --replication-factor 1

### Existing Database Migration

Before starting the updated inventory-service against a pre-Day-13
database, apply:

docs/sql/day13-inventory-reservation-outcomes.sql

This is a one-time migration. Do not rerun it on an already migrated
database or a fresh schema created from the updated entities.

### Manual Verification

- Successful reservation confirmed order 13.
- Insufficient stock cancelled order 15.
- Order 16 remained PENDING during inventory-service downtime and
  became CONFIRMED after recovery.
- Missing product cancelled order 17 with PRODUCT_NOT_FOUND.
- Replaying order 16 did not reserve stock again.
- Replaying rejected order 15 after restocking preserved its rejection
  and left stock unchanged.

### Current Limitations

- MySQL commits and Kafka publishing are separate operations;
  a transactional outbox is not implemented.
- Duplicate event delivery remains possible.
- Unlimited retries can block processing on permanently invalid events;
  dead-letter topic handling is pending.

## Day 14 — Code Review and Reliability Findings

### Reviewed

- Order creation transaction and Kafka acknowledgement handling.
- Durable inventory outcomes and duplicate-event handling.
- Atomic conditional stock reservation.
- Order outcome validation, row locking and status transitions.
- Transaction-aware Redis cache eviction.
- Kafka consumer groups, offsets and retry configuration.
- Database UNIQUE index on inventory.product_id verified.

### Fixes

- Added HTTP 404 mapping for EntityNotFoundException when an order
  is missing.

### Remaining Reliability Work

1. Transactional Outbox for order creation:
   save the order and outgoing event record in one MySQL transaction.
2. Retry classification and Dead Letter Topics:
   preserve permanent failures without endlessly blocking processing.
3. Recovery policy for permanently missing orders and unexpected
   persisted PENDING reservations.
4. Cache recovery for failed eviction and concurrent stale refills.

### Guarantees and Limits

- Matching duplicate outcomes do not change final order status.
- Inventory replay reuses the saved reservation outcome.
- Kafka delivery may contain duplicates.
- Kafka acknowledgement does not imply MySQL commit.
- MySQL and Redis updates are not one atomic transaction.
- Concurrent consumer behaviour was reviewed; a dedicated concurrent
  load test has not yet been performed.

## Day 15 — Order Service Docker Packaging

The Dockerfile packages the prebuilt Spring Boot JAR with a Java 17 runtime.

From the project root in PowerShell, with Docker Desktop and Windows MySQL
running, stop the IntelliJ order-service instance to free port 8081.

```powershell
.\order-service\mvnw.cmd -f order-service/pom.xml package -DskipTests
docker build -t order-service:day15 ./order-service
docker compose up -d kafka

$kafkaId = docker compose ps -q kafka
$kafkaNetwork = (docker inspect $kafkaId | ConvertFrom-Json)[0].NetworkSettings.Networks.PSObject.Properties.Name | Select-Object -First 1

$env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'MySQL password' -AsSecureString)).Password

docker run --rm --name order-service-day15 `
  --network $kafkaNetwork `
  -p 127.0.0.1:8081:8081 `
  -e DB_PASSWORD `
  -e "SPRING_DATASOURCE_URL=jdbc:mysql://host.docker.internal:3306/order_db" `
  -e "KAFKA_BOOTSTRAP_SERVERS=kafka:19092" `
  order-service:day15
```

Verified: `GET /health` returned `200 OK`, `GET /api/orders/13` read an
existing MySQL order, and the Kafka consumers received partition assignments.
Stop the foreground container with Ctrl+C.

## Day 16 — Run the Order System with Docker Compose

The local stack runs the API Gateway, Order Service, Inventory Service, and Notification Service alongside MySQL, Kafka, and Redis. Use `http://localhost:8080` as the API entry point.

### 1. Build the application images

Prerequisites: Java 17 and Docker Desktop with Docker Compose. Run these commands from the repository root in PowerShell:

```powershell
.\order-service\mvnw.cmd -f order-service/pom.xml clean package -DskipTests
.\order-service\mvnw.cmd -f inventory-service/pom.xml clean package -DskipTests
.\order-service\mvnw.cmd -f api-gateway/pom.xml clean package -DskipTests
.\order-service\mvnw.cmd -f notification-service/pom.xml clean package -DskipTests

docker build -t order-service:day20 ./order-service
docker build -t inventory-service:day19 ./inventory-service
docker build -t api-gateway:day16 ./api-gateway
docker build -t notification-service:day19 ./notification-service
```

The image tags match `docker-compose.yml`. Each Dockerfile copies the JAR built by Maven.

### 2. Set the database passwords

Set these variables in the same PowerShell session used to run Compose. On a fresh setup, choose new local passwords. When reusing an existing MySQL volume, enter the passwords already configured for those accounts.

```powershell
$env:MYSQL_ROOT_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Docker MySQL root password' -AsSecureString)).Password
$env:INVENTORY_DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'inventory_user password' -AsSecureString)).Password
$env:ORDER_DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'order_user password' -AsSecureString)).Password
```

Keep real passwords out of the README, Compose file, and Git.

Since Day 25 the root password variable is `MYSQL_ROOT_PASSWORD` (it was
`DAY16_MYSQL_ROOT_PASSWORD`), and the passwords can also go in a `.env` file
based on `.env.example`.

### 3. Start and initialize the infrastructure

Stop any older local instances using the same ports. For example, stop the Day 15 Order Service container if it still owns port `8081`.

```powershell
docker compose -p microservices-day16 config --quiet
docker compose -p microservices-day16 up -d mysql kafka redis
docker compose -p microservices-day16 ps
```

Use `-p microservices-day16` throughout so the stack uses its own project network and named volumes.

On the first run, MySQL initializes `inventory_db` and `inventory_user` from the Compose configuration. Once MySQL is healthy, create the Order Service database and account:

```powershell
docker compose -p microservices-day16 exec mysql mysql -u root -p
```

Enter the Docker MySQL root password. At the `mysql>` prompt, replace the placeholder with the same password entered for `ORDER_DB_PASSWORD`:

```sql
CREATE DATABASE IF NOT EXISTS order_db;
CREATE USER 'order_user'@'%' IDENTIFIED BY 'YOUR_ORDER_DB_PASSWORD';
GRANT ALL PRIVILEGES ON `order_db`.* TO 'order_user'@'%';
EXIT;
```

The database and user setup is a one-time step for a fresh MySQL volume.

Kafka topic auto-creation is disabled. Create the topics before starting the applications:

```powershell
foreach ($topic in @('order-placed', 'inventory-reserved', 'inventory-rejected', 'order-placed.DLT', 'inventory-reserved.DLT', 'inventory-rejected.DLT')) {
    docker compose -p microservices-day16 exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:19092 --create --if-not-exists --topic $topic --partitions 3 --replication-factor 1
    if ($LASTEXITCODE -ne 0) { break }
}

docker compose -p microservices-day16 exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:19092 --list
```

### 4. Start the application services

```powershell
docker compose -p microservices-day16 up -d
docker compose -p microservices-day16 ps
```

The Gateway reaches the backend services by their Compose names. Kafka clients inside Docker connect to `kafka:19092`.

### 5. Run the smoke test

For a fresh database, wait for Inventory Service to start and create its tables. Then open the inventory database using `INVENTORY_DB_PASSWORD`:

```powershell
docker compose -p microservices-day16 exec mysql mysql -h mysql -u inventory_user -p -D inventory_db
```

Seed product `303` with 10 units if it does not already exist:

```sql
INSERT INTO inventory (product_id, quantity, reserved_quantity)
SELECT 303, 10, 0
WHERE NOT EXISTS (SELECT 1 FROM inventory WHERE product_id = 303);
EXIT;
```

1. Send `GET http://localhost:8080/api/inventory/303` and note the available and reserved quantities.
2. Send `POST http://localhost:8080/api/orders` with `Content-Type: application/json`:

   ```json
   {"userId": 1, "productId": 303, "quantity": 1}
   ```

   Expect `201 Created` with status `PENDING`. Save the returned order ID.
3. Send `GET http://localhost:8080/api/orders/<id>`. After Kafka processing, expect `200 OK` and `CONFIRMED`. If the order is still `PENDING`, retry the GET.
4. Read inventory again. With no other orders for that product, reserved stock should increase by one and available stock should decrease by one.
5. Check Notification Service logs for `Order Received` and `Stock reserved` with the same order ID:

   ```powershell
   docker compose -p microservices-day16 logs --tail 60 notification-service
   ```

**Verified locally:** Order `3` was created through the Gateway as `PENDING`, later returned `CONFIRMED`, and appeared in both Notification Service log messages.

To stop the stack while keeping its named volumes:

```powershell
docker compose -p microservices-day16 down
```

## Day 17–18 — Retry Classification and Dead Letter Topic

inventory-service no longer retries every failure forever. Failures are
classified, and records that can never succeed move to a Dead Letter
Topic (DLT) so the partition keeps moving.

### Retry Policy

| Failure | Examples | Behaviour |
|---|---|---|
| Invalid JSON | `JacksonException` | Sent to DLT immediately |
| Event validation failure | `ConstraintViolationException` | Sent to DLT immediately |
| Invalid or conflicting order details | `IllegalArgumentException` | Sent to DLT immediately |
| Anything else (MySQL down, Kafka publish timeout) | `DataAccessException`, `ExecutionException` | Retried with exponential backoff: 2s, 4s, 8s … capped at 30s; sent to DLT after ~5 minutes |

Configuration (`inventory-service/application.properties`):

- `app.kafka.retry.initial-interval-ms=2000`
- `app.kafka.retry.multiplier=2.0`
- `app.kafka.retry.max-interval-ms=30000`
- `app.kafka.retry.max-elapsed-ms=300000`

### Dead Letter Topic

- Failed `order-placed` records go to `order-placed.DLT`, keeping the
  original partition number, so the DLT needs at least 3 partitions.
- The original message is stored unchanged as plain text (a dedicated
  `StringSerializer` template avoids double JSON encoding).
- Spring Kafka adds `kafka_dlt-*` headers with the original topic,
  partition, offset and exception details.
- If the DLT cannot be written (for example Kafka is down), the record is
  not committed and is retried instead of being lost.

Create the topic on an existing stack:

    docker compose -p microservices-day16 exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:19092 --create --if-not-exists --topic order-placed.DLT --partitions 3 --replication-factor 1

Inspect DLT records with headers:

    docker compose -p microservices-day16 exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:19092 --topic order-placed.DLT --from-beginning --property print.key=true --property print.headers=true

### Manual Verification

Verified locally with `inventory-service:day18` on the Compose stack.

| Scenario | Observed result |
|---|---|
| Normal order (order 7, product 303) | `PENDING`, then `CONFIRMED`; reserved stock 7 → 8 |
| Invalid JSON (`not-json`) on `order-placed` | In `order-placed.DLT` immediately, no retries; stored as plain text with `kafka_dlt-*` headers |
| Negative `orderId` | In DLT immediately (`ConstraintViolationException`) |
| Replay of order 7 with quantity 99 | In DLT immediately (`IllegalArgumentException`); stock unchanged; order stayed `CONFIRMED` |
| Each DLT record | Kept its original partition number and key |
| MySQL stopped ~80s while order 7 was replayed | Retried during the outage; processed after MySQL restarted; not added to DLT; stock not reserved again |

Note: notification-service (still unlimited retries) blocked on the poison
records during this test. It was stopped, its `order-placed` offsets for
partitions 0 and 2 were reset to latest, and it caught up with zero lag.

### Limitations

- Only inventory-service uses a DLT. order-service and
  notification-service still retry every failure without limit
  (addressed in Day 19).
- Records in the DLT are not replayed automatically; replay is a manual
  operational step.
- A temporary outage longer than ~5 minutes still moves valid orders to
  the DLT, and those orders remain `PENDING` until replayed.

## Day 19 — Bounded Retries and DLT for Order and Notification Services

order-service and notification-service now use the same failure handling
as inventory-service: permanent failures go to a DLT immediately and
temporary failures retry with exponential backoff (2s → 30s, ~5 minutes).
No consumer can be blocked forever by a single bad record.

### Failure Classification

| Service | Sent to DLT immediately | Retried (~5 min, then DLT) |
|---|---|---|
| order-service | Invalid JSON, validation failure, outcome details that do not match the order, `OrderStatusConflictException` (e.g. rejection for a `CONFIRMED` order) | `OrderNotYetAvailableException` (outcome arrived before the order commit), database/Kafka errors |
| notification-service | Invalid JSON, validation failure | Other errors |
| inventory-service | Unchanged from Day 18 | Unchanged from Day 18 |

Two exception types make this classification exact:

- `OrderNotYetAvailableException` replaces the generic
  `IllegalStateException` for a missing order and is retryable. A real
  order appears within seconds; an order that never committed (phantom
  order) moves to the DLT after ~5 minutes.
- `OrderStatusConflictException` replaces `IllegalStateException` in
  `Order.transitionTo` and is not retryable.

DLT log lines now show the root cause, for example
`reason=Cannot change order 7 from CONFIRMED to CANCELLED`.

### Dead Letter Topics

| Topic | Written by |
|---|---|
| `order-placed.DLT` | inventory-service, notification-service |
| `inventory-reserved.DLT` | order-service, notification-service |
| `inventory-rejected.DLT` | order-service |

DLTs are shared per source topic (Spring Kafka convention). The
`kafka_dlt-original-consumer-group` header identifies which service
failed. A record that fails in two services appears twice.

Create the new topics on an existing stack:

    foreach ($topic in @('inventory-reserved.DLT', 'inventory-rejected.DLT')) { docker compose -p microservices-day16 exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:19092 --create --if-not-exists --topic $topic --partitions 3 --replication-factor 1 }

### Manual Verification

Verified locally with the `day19` images of order-service,
inventory-service and notification-service.

| Scenario | Observed result |
|---|---|
| Normal order (order 8) | `CONFIRMED` |
| Quantity 999 (order 9) | `CANCELLED` |
| Invalid JSON on `inventory-reserved` | DLT immediately from both order-service and notification-service (two records, different group headers) |
| Invalid JSON on `order-placed` | DLT immediately from inventory-service and notification-service; notification-service no longer blocks |
| Rejection with reason `FOO` | DLT immediately (validation) |
| Rejection for `CONFIRMED` order 7 | DLT immediately; order stayed `CONFIRMED` |
| Reserved outcome for order 7 with quantity 99 | DLT immediately; order unchanged |
| Outcome for order 10 published before the order existed | Retried after 2s, 4s and 8s; order created; confirmed on the next retry; not in DLT |
| Outcome for non-existent order 99999 | 13 retries over ~5 minutes, then DLT with `Order not available yet: 99999` |
| Consumer lag after all tests | 0 for order-service, inventory-service and notification-service |

### Limitations

- Retries are blocking: while one record is retried (up to ~5 minutes),
  later records on the same partition wait. Non-blocking retry topics
  would avoid this at the cost of more topics.
- DLT records are not replayed automatically.
- Publishing OrderPlaced before the order commit can still create a
  phantom order; the transactional outbox (Day 20) removes this.

## Day 20 — Transactional Outbox

order-service no longer publishes to Kafka inside `POST /api/orders`.
The order and its OrderPlaced event are saved in one MySQL transaction;
a background publisher sends the event to Kafka after the commit.

### Flow

1. `createOrder` saves the order and an `outbox_events` row containing the
   OrderPlaced JSON in the same transaction. No Kafka call is made.
2. `OutboxPublisher` runs every second (`app.outbox.poll-interval-ms`) and
   calls `OutboxRelay`.
3. `OutboxRelay` locks up to 50 unsent rows
   (`SELECT ... FOR UPDATE SKIP LOCKED`), sends each one, waits for the
   broker acknowledgement and sets `published_at`.
4. On failure it records `attempts` and `last_error`, stops the batch and
   retries on the next poll.

### Table `outbox_events`

| Column | Purpose |
|---|---|
| `aggregate_id` | Order ID |
| `event_type`, `topic`, `message_key` | Where and how the event is sent |
| `payload` | Event JSON, sent unchanged (producer uses `StringSerializer`) |
| `created_at`, `published_at` | `published_at IS NULL` means not yet sent |
| `attempts`, `last_error` | Publish attempts and the latest failure |

Hibernate creates the table (`ddl-auto=update`) with an index on
`(published_at, id)`.

### Guarantees

| Situation | Before Day 20 | After Day 20 |
|---|---|---|
| Kafka down during `POST /api/orders` | 500, order not saved | 201 `PENDING`; event sent when Kafka returns |
| Kafka accepted the event but the MySQL commit failed | Phantom order (stock reserved for a non-existent order) | Not possible: the event exists only if the order committed |
| order-service stops before publishing | — | Event stays in MySQL and is sent after restart |

Delivery is at-least-once: if marking a row as sent fails after Kafka
acknowledged it, the event is sent again. inventory-service already treats
a repeated OrderPlaced as a replay.

Producer timeouts are ordered so a send the outbox treats as failed can
never be delivered later: `request.timeout.ms=5000` and
`delivery.timeout.ms=8000` are below `app.kafka.publish-timeout-seconds=10`.
Without this, sends that timed out while Kafka was down stayed in the
producer buffer and were delivered alongside the retry (four copies of one
event were observed during testing before the fix).

### Manual Verification

| Scenario | Observed result |
|---|---|
| Normal order 11 | Outbox row published, `CONFIRMED`; Kafka message is plain JSON in the previous format; inventory reserved and notification logged it |
| Kafka stopped, order 13 created | `201 PENDING` in 0.46s; publisher logged `TimeoutException: Topic order-placed not present in metadata`; after Kafka restart: `CONFIRMED`, exactly one OrderPlaced message |
| Kafka stopped, order 14 created, order-service stopped, Kafka started, order-service started | Pending event published after restart; `CONFIRMED` |
| OrderPlaced for order 14 sent again | inventory-service reused the saved outcome; reserved stock unchanged (14) |
| Consumer lag after all tests | 0 for all three services |

### Limitations

- Published rows are not deleted yet; a cleanup job is planned for Day 24.
- An order reaches Kafka up to ~1 second after it is created.
- inventory-service result events still use publish-after-commit; this is
  safe because a replayed OrderPlaced republishes the saved outcome.
- While Kafka is unavailable, each poll waits up to 5 seconds
  (`max.block.ms`) before recording the failure.

## Day 21 — Unit Tests

Each service now has fast unit tests (JUnit 6, Mockito, AssertJ) that run
without Docker, MySQL, Kafka or Redis. The previous `contextLoads` tests,
which required the full infrastructure, were removed; integration tests
with Testcontainers follow on Day 22.

### Run the tests

From the repository root in PowerShell:

```powershell
.\order-service\mvnw.cmd -f order-service/pom.xml test
.\order-service\mvnw.cmd -f inventory-service/pom.xml test
.\order-service\mvnw.cmd -f notification-service/pom.xml test
```

`mvnw package` also works without `-DskipTests` now.

### Coverage

| Service | Tests | What is covered |
|---|---|---|
| order-service | 41 | Order status rules and conflicts; outbox event fields and failure tracking; `createOrder` writes the order and an outbox row with the exact JSON consumers expect; outcome matching, missing orders (retryable) and conflicts; outbox relay success, failure, timeout and batch stop; publisher looping and error handling; listener JSON and validation errors |
| inventory-service | 36 | Inventory and reservation entity rules; `tryReserveStock` outcomes; `reserveStock` errors; reservation of new orders, rejection reasons, replay without re-reserving, conflicting replays; listener publishing of reserved/rejected events, publish failures, JSON and validation errors |
| notification-service | 7 | Listener routing, invalid JSON and validation errors |

Real `JsonMapper` and Bean Validation instances are used so JSON parsing
and validation behave as in production. The listener tests assert the
exact exception types that the Kafka error handlers classify as
non-retryable.

### Verification

- All 84 tests passed twice in a row with the Docker stack stopped
  (about 4–10 seconds per service).
- Mutation checks: disabling the order status-conflict rule failed 3
  tests; disabling inventory replay detection failed 4 tests. Both
  changes were reverted.

### Not covered by unit tests

- SQL behaviour: atomic conditional reservation, stock upsert,
  `FOR UPDATE SKIP LOCKED`.
- Kafka error-handler wiring and DLT routing (verified manually on
  Days 18–19).
- Redis caching.

These are covered by the Day 22 integration tests.

## Day 22 — Testcontainers Integration Tests

Integration tests run each service against real MySQL, Kafka and Redis
containers, started fresh for every run on random ports. They use the
same images as Docker Compose (`mysql:8.4`, `apache/kafka:4.1.2`,
`redis:7.4`) and never touch the Compose stack, its data or `.env`.

### How to run

```bash
# Unit tests only (no Docker needed)
./mvnw test

# Unit + integration tests (*IT classes, needs Docker running)
./mvnw verify
```

Integration test classes end in `IT` and run with the Maven failsafe
plugin. Spring Boot `@ServiceConnection` wires the containers into the
application, and the tests create all topics and DLTs with 3 partitions.
Kafka retry backoff is shortened to about 2 seconds so "retried, then
sent to the DLT" cases finish quickly.

### Coverage

| Service | Tests | What is covered |
|---|---|---|
| inventory-service | 17 | Stock upsert; reserving exactly the available amount; unknown product; **20 concurrent reservations against stock 10 reserve exactly 10** (no overselling); OrderPlaced → `inventory-reserved` / `inventory-rejected` (`INSUFFICIENT_STOCK`, `PRODUCT_NOT_FOUND`); replay republishes without reserving twice; invalid JSON and conflicting replay go to `order-placed.DLT` immediately with the original text and `inventory-service` group header; Redis cache fill, eviction after reservation and after adding stock, no eviction after a failed reservation; HTTP 200/404/409/400 |
| order-service | 9 | `POST /api/orders` saves the order and an unpublished outbox row; the relay publishes the exact 4-field JSON and sets `published_at`; two transactions lock different outbox rows (`FOR UPDATE SKIP LOCKED`); reserved → `CONFIRMED`, rejected → `CANCELLED`; rejection for a confirmed order and mismatched quantity go to the DLT and leave the status unchanged; invalid JSON goes to the DLT; an outcome for an order that never exists is retried, then sent to the DLT; unknown order → 404 |
| notification-service | 3 | OrderPlaced and InventoryReserved events reach the notification service; invalid JSON goes to `order-placed.DLT` with the `notification-service` group header and the next message on the same partition is still processed |

In order-service tests the scheduled outbox publisher is replaced with a
mock and the relay is called directly, so publishing is deterministic.

### Finding: Redis cache writes are asynchronous

With Spring Data Redis 4 and Lettuce, cache `put` and `evict` send the
Redis command without waiting for it to finish. The first version of the
cache test checked for eviction immediately and failed 20 times out of
50. The tests now wait (up to 5 seconds) for the key to appear or
disappear. In production this means a cache entry can remain for a few
milliseconds after a reservation commits. Making writes synchronous
(`immediateWrites`) is a possible Day 24 change.

### Verification

- `./mvnw verify` passed twice in a row for all three services:
  77 unit + 29 integration tests (about 20–50 seconds per service,
  mostly container start-up).
- The fixed cache tests passed 150 repeated runs.
- `./mvnw test` still passes with Docker unreachable (84 unit tests).

### Not covered by integration tests

- One end-to-end test across all three services (each service is a
  separate Maven project; verified manually on Days 18–20).
- Outbox publishing while Kafka is down (verified manually on Day 20).
- The order-service WebClient stock lookup.

## Day 23 — GitHub Actions CI and GHCR Images

The workflow in `.github/workflows/ci.yml` builds, tests and publishes
all four services.

### What runs when

| Event | `test` job | `publish` job |
|---|---|---|
| Push to `main` | Yes | Yes, after all tests pass |
| Pull request | Yes | No |
| Manual run (Actions tab → Run workflow) | Yes | Only when run on `main` |

- **test:** runs `./mvnw -B verify` for each service in parallel
  (unit tests and Testcontainers integration tests; GitHub's Linux
  runners include Docker). A failing service doesn't stop the others,
  and its test reports are uploaded as a run artifact for 7 days.
- **publish:** builds each jar, then its Docker image, and pushes it to
  GitHub Container Registry using the workflow's built-in
  `GITHUB_TOKEN`. No extra secrets are needed.

A newer push to the same branch cancels the older run. The workflow
token is read-only except for `packages: write` in the publish job.

### Images

| Service | Image |
|---|---|
| api-gateway | `ghcr.io/karan-sahani-dev/api-gateway` |
| order-service | `ghcr.io/karan-sahani-dev/order-service` |
| inventory-service | `ghcr.io/karan-sahani-dev/inventory-service` |
| notification-service | `ghcr.io/karan-sahani-dev/notification-service` |

Each image is tagged:

- `sha-<short commit>`: fixed, identifies the exact code in the image.
- `latest`: the newest build from `main`.

The images are public, so no login is needed to pull them:

```bash
docker pull ghcr.io/karan-sahani-dev/order-service:latest
```

They contain no passwords; database credentials are supplied through
environment variables at run time. Package visibility can be changed in
GitHub under the profile's Packages → package → Package settings.

`docker-compose.yml` still uses the locally built `day…` tags. Moving
Compose to consistent tags and the GHCR images is part of Days 24–25.

### Other changes

- The four `mvnw` scripts are now marked executable in Git. They were
  stored as `100644`, which made `./mvnw` fail with "Permission denied"
  on Linux.

### Verification

- `actionlint` 1.7.12 (including shellcheck on `run` steps): no findings.
- A clean Linux checkout of the committed files (`eclipse-temurin:17-jdk`)
  runs `./mvnw` and builds the order-service jar.
- The publish steps run locally: all four jars packaged and all four
  images built; the api-gateway image started in about 3.5 seconds.
- First run on GitHub (commit `b8fcc91`): all four test jobs and all
  four publish jobs passed in about 2.5 minutes. Each image has the
  `latest` and `sha-b8fcc91` tags; `api-gateway:sha-b8fcc91` was pulled
  without login and started in about 3 seconds.

## Day 24a — Production Setup: Health, Self-Setup, Flyway, Non-Root Images

Day 24 is split in two. Day 24a makes the stack start correctly on a
fresh server by itself; Day 24b adds the rejected-order notification,
outbox cleanup and synchronous Redis cache writes.

### Health checks and startup order

All four services include Spring Boot Actuator and expose only
`/actuator/health` (status only, no details; other endpoints return
404). Docker Compose uses it for healthchecks, and Kafka has its own.
Services start in this order:

```text
mysql, redis, kafka (healthy)
  -> kafka-init (creates topics, then exits)
  -> inventory-service, notification-service (healthy)
  -> order-service (healthy)
  -> api-gateway
```

### A fresh server sets itself up

- **Kafka topics:** the one-shot `kafka-init` service creates all six
  topics (three main topics and three DLTs, 3 partitions each). Topics
  that already exist are skipped, so it is safe on every start. The
  manual topic loop from Day 16 is no longer needed.
- **Order database:** `mysql/init/01-order-db.sh` creates `order_db` and
  `order_user`, with the password from `ORDER_DB_PASSWORD`. MySQL runs
  init scripts only when its data volume is empty, so existing volumes
  are unaffected. The manual SQL from Day 16 is no longer needed on a
  new volume.

### Flyway and the prod profile

- order-service and inventory-service manage their tables with Flyway
  (`src/main/resources/db/migration/V1__initial_schema.sql`). V1 is the
  exact schema Hibernate had created.
- Existing databases are baselined at version 1
  (`spring.flyway.baseline-on-migrate=true`): Flyway records them as up
  to date and changes nothing. This also applies to the local MySQL used
  for IDE runs; Flyway adds a `flyway_schema_history` table there on the
  next start.
- `application-prod.properties` (enabled in Compose with
  `SPRING_PROFILES_ACTIVE=prod`): `ddl-auto=validate`, `show-sql=false`,
  `open-in-view=false`. Hibernate only checks the schema and never
  changes it.
- IDE runs without a profile keep `ddl-auto=update` and SQL logging.
- Integration tests use `ddl-auto=validate` against a Flyway-created
  database, so CI fails if a migration doesn't match the entities.

### Images

- Every image runs as a non-root `app` user.
- Compose uses the CI images
  `ghcr.io/karan-sahani-dev/<service>:${IMAGE_TAG:-latest}`, and each
  service also has a `build:` section.

```bash
# Use the images published by CI
docker compose -p microservices-day16 pull
docker compose -p microservices-day16 up -d

# Or build locally: package each service, then build with a tag
./mvnw -DskipTests package          # in each service folder
IMAGE_TAG=local docker compose -p microservices-day16 build
IMAGE_TAG=local docker compose -p microservices-day16 up -d
```

### Verification

- `./mvnw verify` passed for all four services, including new
  `/actuator/health` tests. Removing a column from a V1 script made
  startup fail with "Schema validation: missing column", so the check
  works.
- **Existing stack** (`microservices-day16` volumes): Flyway baselined
  both databases with no changes; existing data was intact (product 303
  at quantity 20, reserved 14); healthchecks controlled the startup
  order; all services ran as `app` (uid 999); the prod profile was
  active with no SQL in the logs. Order 15 was CONFIRMED, order 16
  (999 units) CANCELLED, with notifications.
- **Fresh stack** (separate project, empty volumes): healthy in 49
  seconds with no manual steps. All six topics, `order_db`/`order_user`
  and Flyway V1 in both databases were created automatically. An order
  for 2 units was CONFIRMED and one for 50 units CANCELLED. The test
  project and its volumes were then removed.
- Port 8080 was in use by another local project during testing, so the
  gateway was tested on port 18080 with a temporary override file; the
  committed Compose file still uses 8080.

## Day 24b — Rejected-Order Notifications, Outbox Cleanup, Immediate Cache Writes

### Order-rejected notification

notification-service now also listens to `inventory-rejected` and logs:

```text
Order rejected | userId=1 | orderId=18 | productId=303 | quantity=999 | reason=INSUFFICIENT_STOCK
```

The event is validated like the others (positive ids and quantity,
non-blank `reason`). Invalid messages go to `inventory-rejected.DLT`
with the `notification-service` group header.

Because the consumer group uses `auto-offset-reset=earliest`, the first
start after this change reads the topic's existing history once. On the
local stack this logged four old rejections; a new server starts with
empty topics.

### Outbox cleanup

Sent outbox rows are only history. `OutboxCleanup` deletes rows whose
`published_at` is older than the retention period, in batches, each in
its own short transaction. Unsent rows (`published_at IS NULL`) never
match, so an event still waiting for Kafka is never deleted.

| Property | Default |
|---|---|
| `app.outbox.cleanup.retention-days` | `7` |
| `app.outbox.cleanup.batch-size` | `500` |
| `app.outbox.cleanup.initial-delay-ms` | `60000` (1 minute after start) |
| `app.outbox.cleanup.interval-ms` | `3600000` (every hour) |

A failed run (for example, MySQL down) is logged and retried at the next
run. Running several order-service instances is safe.

### Immediate Redis cache writes

`RedisCacheConfig` now uses a cache writer with `immediateWrites()`, so
cache puts and evictions have finished before the method returns. This
removes the short stale-cache window found on Day 22. The cache tests
check Redis immediately again and act as a guard: with the old writer,
71 of 150 repeated runs failed; with the new writer, all 150 passed.

### Verification

- `./mvnw verify` passed twice for all four services: 94 unit and
  35 integration tests (new: 4 notification unit, 2 notification
  integration, 5 cleanup unit and 2 cleanup integration tests on MySQL).
- Local stack with Day 24b images:
  - order 17 (1 unit) CONFIRMED; order 18 (999 units) and order 19
    (unknown product) CANCELLED, with `Order rejected` notifications for
    `INSUFFICIENT_STOCK` and `PRODUCT_NOT_FOUND`;
  - outbox cleanup with normal settings deleted nothing (no sent row was
    older than 7 days); with retention temporarily set to 0 days it
    deleted all 9 sent rows and left all orders untouched; after
    restoring normal settings, order 20 was CONFIRMED.

## Day 25 — One-Command Quick Start, Demo Scripts and Optional Public Demo

The project now runs on any machine with Docker using the images CI
publishes, and it can be shown to others with a temporary public link. A
permanent cloud deployment is left for later; the Day 24 work (health
checks, Flyway, prod profile, non-root images) already prepares for it.

### Easy start

- `.env.example` lists every setting with placeholder values; copy it to
  `.env` (which Git ignores) and set the three passwords.
- The MySQL root password variable is now `MYSQL_ROOT_PASSWORD`
  (previously `DAY16_MYSQL_ROOT_PASSWORD`). With an existing `.env`, rename
  that key and keep its value.
- Host ports are configurable: `GATEWAY_PORT`, `ORDER_PORT`,
  `INVENTORY_PORT`, `KAFKA_PORT`, `REDIS_PORT`. Defaults are unchanged and
  everything stays bound to `127.0.0.1`.
- Existing stacks keep working with their project name, for example
  `docker compose -p microservices-day16 up -d` keeps its data.

### Demo scripts

`scripts/demo.sh` (bash) and `scripts/demo.ps1` (PowerShell) add stock for
product 9001, place a 1-unit and a 9999-unit order, wait for both outcomes
and print the stock and the notification log lines. Options:

| Setting | bash | PowerShell |
|---|---|---|
| Gateway address | `BASE_URL=http://localhost:18080` | `-BaseUrl http://localhost:18080` |
| Login for the public link | `DEMO_USER=demo DEMO_PASSWORD=...` | `-DemoUser demo` (asks for the password) |
| Compose project for the logs | `COMPOSE_PROJECT=microservices-day16` | `-ComposeProject microservices-day16` |

### Optional public demo through Cloudflare Tunnel

`docker-compose.public.yml` adds two containers in front of the gateway. No
server, open port or account is needed:

```text
Internet -> Cloudflare quick tunnel -> cloudflared -> caddy -> api-gateway
```

- **Caddy** (`deploy/Caddyfile`): GET requests are open; POST, PUT and
  DELETE need the `DEMO_USER`/`DEMO_PASSWORD` login from `.env`. The
  password is hashed with bcrypt inside the container when it starts.
- **cloudflared**: opens a free quick tunnel and logs a random
  `https://<words>.trycloudflare.com` address, new on each start.

```bash
# Set DEMO_USER and DEMO_PASSWORD in .env first
docker compose -f docker-compose.yml -f docker-compose.public.yml up -d
docker compose -f docker-compose.yml -f docker-compose.public.yml logs cloudflared | grep trycloudflare

# Stop only the public link (the local stack keeps running)
docker compose -f docker-compose.yml -f docker-compose.public.yml stop cloudflared caddy
```

The link works only while this machine and Docker are running. Quick
tunnels are meant for testing and demos, without uptime guarantees.

### Verification

- **Fresh copy, as a new user would do it:** the tracked files only, in a
  separate folder, with a `.env` made from `.env.example` and throwaway
  passwords, project `day25-fresh` and `GATEWAY_PORT=18080`.
  `docker compose up -d` pulled the GHCR images and all services were
  healthy after about 3 minutes, with no manual steps.
- Both demo scripts: the 1-unit orders were CONFIRMED, the 9999-unit
  orders CANCELLED, and the notification lines included `Order rejected`
  with `reason=INSUFFICIENT_STOCK`.
- Public link through `trycloudflare.com`:
  - GET without a login returned 200;
  - POST without a login, and with a wrong password, returned 401;
  - the demo script with the login placed orders through the link;
  - after stopping the tunnel the link returned Cloudflare error 530,
    while the local gateway kept working.
- The existing `microservices-day16` stack started with the new Compose
  file and kept its data (orders 1–20, product 303).
