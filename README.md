# Microservices Order System

[![CI](https://github.com/karan-sahani-dev/microservices-order-system/actions/workflows/ci.yml/badge.svg)](https://github.com/karan-sahani-dev/microservices-order-system/actions/workflows/ci.yml)

An event-driven order system in Java and Spring Boot: an order is placed
through an API gateway, stock is reserved asynchronously over Kafka, and the
order ends up CONFIRMED or CANCELLED, with no lost or duplicated stock even
when a service or the broker is down.

**Highlights:** transactional outbox · idempotent consumers · bounded retries
with dead-letter topics · Redis cache · circuit breaker · Flyway ·
Testcontainers integration tests · CI that publishes Docker images ·
one-command start.

## Contents

- [Architecture](#architecture)
- [How an order flows](#how-an-order-flows)
- [Quick start](#quick-start-docker-only)
- [API](#api)
- [Features](#features)
- [Design decisions](#design-decisions)
- [Tech stack](#tech-stack)
- [Testing and CI](#testing-and-ci)
- [Known limitations and next steps](#known-limitations-and-next-steps)
- [Project structure](#project-structure)
- [Development log](docs/DEVLOG.md)

## Architecture

```mermaid
flowchart LR
    client([Client]) -->|HTTP :8080| gw[api-gateway<br/>routing + circuit breaker]

    gw -->|/api/orders/**| os[order-service<br/>:8081]
    gw -->|/api/inventory/**| is[inventory-service<br/>:8082]
    os -.->|stock lookup, HTTP| is

    os --- odb[(MySQL<br/>order_db<br/>orders + outbox_events)]
    is --- idb[(MySQL<br/>inventory_db<br/>inventory + reservations)]
    is --- redis[(Redis<br/>stock cache)]

    subgraph kafka [Kafka]
        t1[[order-placed]]
        t2[[inventory-reserved]]
        t3[[inventory-rejected]]
    end

    os -->|outbox relay| t1
    t1 --> is
    is --> t2
    is --> t3
    t2 --> os
    t3 --> os
    t1 --> ns[notification-service<br/>:8083]
    t2 --> ns
    t3 --> ns
```

- Four Spring Boot services, each a separate Maven project, image and
  process.
- **order-service** and **inventory-service** each own their database
  (`order_db`, `inventory_db`) with separate MySQL users; one MySQL server
  hosts both.
- Every topic has a dead-letter topic (`<topic>.DLT`) for events that cannot
  be processed. Topics have 3 partitions and use the order id as key, so all
  events of one order stay in order.
- Only the gateway is meant to be called by clients. With the optional
  public demo, Caddy and a Cloudflare tunnel sit in front of it.

## How an order flows

```mermaid
sequenceDiagram
    autonumber
    actor C as Client
    participant G as api-gateway
    participant O as order-service
    participant DB as order_db
    participant K as Kafka
    participant I as inventory-service
    participant N as notification-service

    C->>G: POST /api/orders
    G->>O: forward
    O->>DB: one transaction: order (PENDING) + outbox row
    O-->>C: 201 Created, status PENDING
    loop every second
        O->>DB: read unsent outbox rows (FOR UPDATE SKIP LOCKED)
        O->>K: publish order-placed, then mark row sent
    end
    K->>I: order-placed
    K->>N: order-placed → "Order Received"
    I->>I: reserve stock once per order id (MySQL), evict cache
    alt enough stock
        I->>K: inventory-reserved
        K->>O: order → CONFIRMED
        K->>N: "Stock reserved"
    else not enough stock or unknown product
        I->>K: inventory-rejected (reason)
        K->>O: order → CANCELLED
        K->>N: "Order rejected" with reason
    end
    C->>G: GET /api/orders/{id}
    G->>O: forward
    O-->>C: CONFIRMED or CANCELLED
```

If Kafka or inventory-service is down, the order stays PENDING: the outbox
row waits and is sent later, and the reservation happens when the service is
back. No order is lost.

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

Stop with `docker compose down` (add `-v` to delete all data too).

**Public demo link (optional):** `docker-compose.public.yml` adds a free
Cloudflare quick tunnel from your machine, with a login required for write
requests. See [Day 25 in the development log](docs/DEVLOG.md#day-25--one-command-quick-start-demo-scripts-and-optional-public-demo).

**Build the images yourself:** package each service with `./mvnw package`,
then `IMAGE_TAG=local docker compose build` and
`IMAGE_TAG=local docker compose up -d`.

## API

All requests go through the gateway at `http://localhost:8080`.

| Method | Path | What it does |
|---|---|---|
| POST | `/api/orders` | Place an order: `{"userId":1,"productId":303,"quantity":2}` → `201`, status `PENDING` |
| GET | `/api/orders/{id}` | Order with its status: `PENDING`, `CONFIRMED` or `CANCELLED` |
| GET | `/api/orders/inventory/{productId}` | Stock as seen by order-service (synchronous HTTP call to inventory-service, 3 s timeout) |
| POST | `/api/inventory` | Create a product's stock or add to it: `{"productId":303,"quantity":10}` |
| GET | `/api/inventory/{productId}` | Stock: `quantity`, `reservedQuantity`, `availableQuantity` (served from Redis when cached) |
| POST | `/api/inventory/reserve` | Reserve stock directly (see [known limitations](#known-limitations-and-next-steps)) |

Errors are JSON: `400` for invalid input, `404` for an unknown order or
product, `409` for insufficient stock on a direct reservation, and `503`
from the gateway when inventory-service is unavailable. Most use problem
details (`application/problem+json`); validation errors on orders use plain
`application/json`. Each service also has `/actuator/health`.

Example:

```bash
curl -X POST http://localhost:8080/api/inventory -H 'Content-Type: application/json' -d '{"productId":303,"quantity":10}'
curl -X POST http://localhost:8080/api/orders -H 'Content-Type: application/json' -d '{"userId":1,"productId":303,"quantity":2}'
curl http://localhost:8080/api/orders/1
```

## Features

**Reliability**
- **Transactional outbox:** the order and its `order-placed` event are saved
  in one MySQL transaction; a relay publishes unsent rows every second, so a
  Kafka outage never loses an event. Sent rows are deleted after 7 days.
- **Idempotent reservations:** inventory-service stores one reservation per
  order id. A redelivered event replays the stored result instead of
  reserving stock twice.
- **Safe status changes:** an order moves from PENDING to CONFIRMED or
  CANCELLED once; a conflicting late event is rejected and goes to the DLT.
- **Bounded retries and dead-letter topics:** temporary failures are retried
  with exponential backoff (2 s, doubling, up to 30 s, about 5 minutes in
  total); invalid or impossible events go straight to `<topic>.DLT`.

**Performance and resilience**
- **Redis cache-aside** for stock lookups (5-minute TTL), evicted only after
  the database transaction commits.
- **Circuit breaker** (Resilience4j) on the gateway's inventory route: after
  repeated failures, calls fail fast with a `503` fallback and recover
  automatically.

**Operations**
- **Docker Compose stack** with health checks and startup order; topics,
  databases and users are created automatically.
- **Flyway** migrations, `prod` profile with schema validation, non-root
  container images, health endpoints only (no other actuator endpoints).
- **CI/CD:** GitHub Actions runs all tests for every push and pull request
  and publishes the four images to GHCR from `main`.

## Design decisions

- **Asynchronous reservation over Kafka instead of a direct HTTP call.**
  Placing an order does not depend on inventory-service being up; the order
  answers `PENDING` immediately and completes when the event is processed.
- **Outbox instead of sending to Kafka inside the request.** Writing to MySQL
  and Kafka cannot be one atomic step. Saving the event with the order and
  relaying it afterwards gives at-least-once delivery without losing events;
  `FOR UPDATE SKIP LOCKED` lets several instances relay safely.
- **At-least-once delivery plus idempotent consumers** instead of
  exactly-once. Duplicates are expected and handled by storing one
  reservation per order and allowing each order status change once.
- **A database per service.** Each service owns its tables and MySQL user;
  services share data only through events and APIs.
- **Order id as the Kafka key**, so all events for one order go to the same
  partition and are processed in order.
- **Retry classification.** Retrying a malformed event can never succeed, so
  parse and validation errors go to the DLT at once instead of blocking the
  partition for minutes.
- **Cache eviction after commit.** Evicting inside the transaction could let
  another request cache the old value before the commit; evicting after it
  avoids that.

## Tech stack

| Area | Technology |
|---|---|
| Language and framework | Java 17, Spring Boot 4.1 (Spring Framework 7), Jackson 3 |
| Gateway | Spring Cloud Gateway (WebFlux), Spring Cloud 2025.1, Resilience4j |
| Data | MySQL 8.4, Spring Data JPA / Hibernate 7, Flyway |
| Messaging | Apache Kafka 4.1 (KRaft mode), Spring Kafka |
| Cache | Redis 7.4, Spring Data Redis |
| Tests | JUnit, Mockito, AssertJ, Testcontainers, Awaitility |
| Build and delivery | Maven Wrapper, Docker, Docker Compose, GitHub Actions, GHCR |

## Testing and CI

- **94 unit tests** (no Docker needed) and **35 integration tests** that run
  against real MySQL, Kafka and Redis containers with Testcontainers.
- Integration tests cover the outbox relay and cleanup, the full Kafka
  flows, idempotent replays, DLT routing, cache behaviour, SQL constraints,
  the APIs and health endpoints.

```bash
cd order-service        # or inventory-service, notification-service, api-gateway
./mvnw test             # unit tests only
./mvnw verify           # unit + integration tests (Docker must be running)
```

CI ([`ci.yml`](.github/workflows/ci.yml)) runs `./mvnw verify` for all four
services in parallel. On `main` it then publishes
`ghcr.io/karan-sahani-dev/<service>` with the tags `latest` and
`sha-<commit>`.

## Known limitations and next steps

- **No authentication.** Anyone who can reach the gateway can call every
  endpoint. The optional public demo puts a login in front of write
  requests; JWT authentication at the gateway is a next step.
- **`POST /api/inventory/reserve` is exposed through the gateway.** It
  reserves stock without an order. Order reservations happen over Kafka, so
  this endpoint should be internal only or removed.
- **inventory-service publishes outcomes without an outbox.** It saves the
  reservation first and then publishes; if publishing fails, Kafka
  redelivers the order event and the stored result is published again.
  This is safe because the reservation is idempotent, but delivery is
  at-least-once.
- **Notifications are log lines.** No email or SMS is sent, and old events
  can be logged again when the consumer group starts from the beginning.
- **Single Kafka broker** (replication factor 1) and one MySQL server: fine
  for development and demos, not for high availability.
- **No tracing or metrics yet:** next steps are distributed tracing
  (OpenTelemetry/Zipkin), Prometheus metrics and a load test.
- **Not deployed to a cloud server yet.** The stack is ready for a single
  VM with Docker Compose; that is planned for later.

## Project structure

```text
.
├── api-gateway/            Spring Cloud Gateway, circuit breaker, fallback
├── order-service/          Orders, outbox relay and cleanup, outcome listener
├── inventory-service/      Stock, reservations, Redis cache, outcome publisher
├── notification-service/   Kafka listeners that log notifications
├── mysql/init/             Creates order_db and order_user on first start
├── deploy/Caddyfile        Login for write requests in the public demo
├── scripts/                demo.sh and demo.ps1
├── docs/                   Development log, demo video guide, SQL notes
├── docker-compose.yml      Full stack
├── docker-compose.public.yml  Optional public demo (Caddy + Cloudflare tunnel)
└── .github/workflows/ci.yml   Tests and image publishing
```

Each service has its own `pom.xml`, Maven Wrapper, `Dockerfile` and tests.
The [development log](docs/DEVLOG.md) records how the project was built,
day by day.
