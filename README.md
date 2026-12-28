# StockForge — High-Concurrency Inventory & Reservation Platform

[![CI](https://github.com/madhawaawishka/StockForge/actions/workflows/ci.yml/badge.svg)](https://github.com/madhawaawishka/StockForge/actions/workflows/ci.yml)
[![Java 21](https://img.shields.io/badge/Java-21-orange.svg)](https://adoptium.net/)
[![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1.4-green.svg)](https://spring.io/projects/spring-boot)
[![PostgreSQL 18](https://img.shields.io/badge/PostgreSQL-18.6-blue.svg)](https://www.postgresql.org/)
[![Apache Kafka 4](https://img.shields.io/badge/Apache%20Kafka-4.3.1%20KRaft-red.svg)](https://kafka.apache.org/)
[![Redis 8](https://img.shields.io/badge/Redis-8.8-critical.svg)](https://redis.io/)
[![OpenTelemetry](https://img.shields.io/badge/OpenTelemetry-Enabled-purple.svg)](https://opentelemetry.io/)

**How do you sell 500 units to thousands of people who all click "buy" in the exact same second — without overselling, double-charging, or losing an order — and keep working when a dependency fails?**

StockForge is a portfolio-grade, distributed flash-sale and inventory platform built with **5 Spring Boot microservices**, an **event-driven saga orchestrator over Apache Kafka (KRaft)**, and guarantees that are enforced and tested: no overselling via atomic conditional database updates and CHECK constraints, transactional outbox/inbox messaging, saga compensation, distributed rate limiting, and observability with SLO alerts.

---

## 🎬 Proof, Not Claims — a Live Run of the Real Stack

![StockForge showcase: Swagger UI, concurrency and chaos proof, Grafana, Kafka UI](docs/assets/stockforge-showcase.gif)

Every frame is captured from the running system, nothing is mocked or canned:

1. **Swagger UI, driven for real** (authorize with a JWT, fill the form, *Execute*): create a product, read availability with a weak ETag, reserve stock, **replay the same `Idempotency-Key`** and see `Idempotent-Replayed: true`, place an order with a forced payment failure, watch the saga go `PENDING_PAYMENT → CANCELLED`, then read the same order as another user and get a `404` (BOLA defence).
2. **A terminal proof against PostgreSQL** ([`scripts/demo/engineering_proof.py`](scripts/demo/engineering_proof.py), full output in [`docs/assets/engineering-proof.txt`](docs/assets/engineering-proof.txt)):

   | Act | What is thrown at the system | What is verified |
   | :--- | :--- | :--- |
   | 1. Oversell race | 200 buyers released by a barrier in the same instant, 50 units | exactly 50 × `201`, 150 × `409`; `available + reserved + sold = total`; reservation rows match the counters |
   | 2. Idempotency race | one `Idempotency-Key` from 8 connections at once | every `201` carries the same reservation id; one row in the database; stock deducted once |
   | 3. Saga compensation | payment forced to fail | order `CANCELLED`, full audit trail in `order_status_history`, all units available again |
   | 4. Kafka outage | `docker compose stop kafka`, then 5 checkouts | all 5 answered `202`; 10 events wait in the outbox; after the broker returns the relay drains them and all 5 sagas reach `CONFIRMED` |
   | 5. Invariant audit | [`scripts/check-invariants.sql`](scripts/check-invariants.sql) across all four service schemas | *All invariants hold* |

3. **Grafana and Kafka UI captured right after that load** — invariant violations `0`, nothing dead-lettered, the saga topics and their outbox-published events. The one red tile ("events published within 1 s") is the Act 4 Kafka outage delaying delivery, which is exactly what it is meant to show.

Reproduce it yourself (the proof stops the Kafka container for about a minute):

```bash
docker compose --profile apps --profile tools up -d --wait
python scripts/demo/engineering_proof.py                 # all five acts, exits non-zero if any guarantee fails
pip install playwright pillow                            # optional: re-record the GIFs (uses your installed Edge/Chrome)
python scripts/demo/showcase_gif.py                      # whole GIF
python scripts/demo/swagger_walkthrough.py               # only the Swagger UI part
```

The standalone [Swagger UI session](docs/assets/swagger-walkthrough.gif) is also available on its own. The proof measures guarantees, not speed: latency under open-model load is measured with k6 below.

---

## 🌐 Web Portals & Operational UIs

When the platform is running, access all developer tools and management consoles directly in your browser. The gateway URLs use port 8088, as set by [`.env.example`](.env.example); without a `.env` file the gateway is on 8080:

| Portal / Tool | URL | Default Credentials / Purpose |
| :--- | :--- | :--- |
| **Interactive Demo Dashboard** | [http://localhost:8088/](http://localhost:8088/) | Complete interactive showcase: User switcher (Admin, Alice, Bob), live stock meter, saga pipeline, and 8-step demo accordion |
| **Swagger UI / OpenAPI** | [http://localhost:8088/swagger-ui.html](http://localhost:8088/swagger-ui.html) | Interactive REST API tester. Every endpoint documents its real responses (201/202/304/404/409/422/429 + problem types). Authorize with `python scripts/dev-token.py` (`--admin` for admin endpoints) |
| **Grafana** | [http://localhost:3000](http://localhost:3000) | Anonymous Admin. Real-time RED metrics, JVM stats, latency percentiles & invariants |
| **Kafka UI** | [http://localhost:8090](http://localhost:8090) | Inspect Kafka topics (`order-events`, `inventory-events`), message payloads & consumer lag |
| **Prometheus** | [http://localhost:9090](http://localhost:9090) | Metric scrape targets, SLO burn-rate recording rules & alerts (`/alerts`) |
| **PostgreSQL** | `localhost:5432` | DB: `stockforge`, User: `stockforge_admin`, Pass: `admin_local_only` |
| **Redis** | `localhost:6379` | Cache-aside & token-bucket rate limiter. No password |

---

## 🚀 Interactive Live Showcase (`http://localhost:8088/`)

The gateway serves a single-page workbench for live demonstrations. It is a local development tool: it signs its own tokens with the local key, so it is off unless `GATEWAY_DEMO_PAGE_ENABLED=true`, which `docker-compose.yml` and the `local` profile set.

![Interactive Demo Dashboard](docs/assets/demo-dashboard-active.png)

### Key Capabilities Built into the Interface:
1. **Zero-Configuration Persona Switching:**
   * Switch between **Admin** (`ROLE_ADMIN`), **Alice** (`CUSTOMER`), **Bob** (`CUSTOMER`), or generate a **Random New User** with a single click.
   * Client-side WebCrypto automatically signs valid HMAC-SHA256 JWT tokens using the local development secret—no external identity provider or CLI tools required.
   * A **Copy JWT** button enables instant token copying for testing in Swagger UI or `curl`.
2. **Interactive 8-Step Accordion Demo Sequence:**
   * Expand the guided demo sequence at the top of the dashboard.
   * Execute steps sequentially (**Run Step 1** through **Run Step 8**) to test every distributed system guarantee:
     * **Step 1 — Create Flash-Sale Product (Admin):** Mints UUIDv7 product with stock conservation invariants (`available + reserved + sold = total`).
     * **Step 2 — Check Availability & ETag Caching (Alice):** A conditional GET with the previous `ETag` returns `304 Not Modified` while nothing changed; repeated reads within about two seconds come from Redis.
     * **Step 3 — Reserve Stock Atomically (Alice):** Executes conditional SQL `UPDATE ... WHERE available_quantity >= qty` with mandatory `Idempotency-Key`.
     * **Step 4 — Verify At-Most-Once Idempotent Replay:** Re-submits the exact same reservation payload. Confirms header `Idempotent-Replayed: true` with zero extra stock deduction.
     * **Step 5 — Happy-Path Saga Checkout:** Submits order via `202 Accepted + Location`, triggers Kafka saga, and watches state advance to `CONFIRMED`.
     * **Step 6 — Saga Failure & Automatic Compensation:** Injects `X-Payment-Simulation: FAILED`, triggers compensating transactions, transitions order to `CANCELLED`, restores stock to `AVAILABLE`, and fires a cancellation notification.
     * **Step 7 — Broken Object-Level Authorization (BOLA Defense):** Switches to Bob and attempts to read Alice's order. The gateway returns `404 Not Found` instead of `403`, preventing ID harvesting (OWASP API Top 10 #1).
     * **Step 8 — High-Concurrency Flash-Sale Burst:** Fires 15 parallel simulated buyers at the remaining stock, then compares the stock before and after: winners get `201 Created`, losers get `409 Conflict`, and the number of winners must equal the units that left the available stock.
3. **Live Product Stock Distribution Meter:**
   * Visual multi-colored progress bar dynamically displaying real-time allocation of Available (Green), Reserved (Amber), and Sold (Indigo) quantities.
4. **Saga State Machine Stepper & Audit Trail:**
   * Interactive 4-node pipeline tracker with complete timestamped audit history (`order_status_history`).
5. **Live HTTP & Problem Details Console:**
   * Inspects HTTP methods, paths, status badges, response headers (`Idempotent-Replayed`, `Location`), RFC 9457 Problem Details, and latency timings in real time.

---

## 📊 Measured Benchmark Results (Evidence, Not Claims)

Every benchmark was measured on reproducible hardware under realistic high-concurrency open-model arrival rates ([docs/benchmarks](docs/benchmarks/README.md)):

| Metric / Dimension | Result | Empirical Evidence & Operational Analysis |
| :--- | :--- | :--- |
| **Oversell Guarantee** | **0 Units** | In a 500-unit flash sale with 5,000 buyers arriving at 500 req/s, exactly 500 units were sold across all runs. Zero double allocations. |
| **Latency Under Load** | **P99: 119–254 ms** | Reservation P99 latency maintained between 119–254 ms at 500 req/s through the gateway (objective: <300 ms). Sold-out responses answered in **4–5 ms** median. |
| **Concurrency Strategy** | **Atomic UPDATE** | Atomic conditional `UPDATE ... WHERE available_quantity >= qty` yielded 0 errors. Both pessimistic (`SELECT FOR UPDATE`) and optimistic (version column) locking starved connection pools (up to 191 waiting connections) — optimistic locking also undersold (461 and 465 of 500), because requests ran out of retries or connections while stock remained. |
| **Virtual Threads** | **P99: 119–217 ms** | Java 21 Virtual Threads improved gateway P99 latency to **119–217 ms vs. 383–955 ms** on standard platform threads under identical load. |
| **Partial Indexes** | **0.8 ms / 0.4 ms** | Reservation expiry and outbox relay polling queries executed in **0.8 ms and 0.4 ms** instead of 55 ms and 328 ms across 0.5M and 1.15M rows. |
| **Fault Resilience** | **No lost events in the fault tests** | Redis outage ➔ reads served from PostgreSQL; DB network partition ➔ 503 + `Retry-After` bounded by socket timeouts with self-recovery; Kafka broker paused ➔ events safely buffered in outbox table and delivered upon reconnection; instance stopped mid-request ➔ the in-flight reservation completes and no event is lost; redelivered messages are applied once. |

> Every load run concludes with an automated database invariant verification check ([`scripts/check-invariants.sql`](scripts/check-invariants.sql)).

---

## 🏗️ Architecture & Distributed Systems Design

```mermaid
flowchart LR
    client(["Client / Web UI"]) -- "REST + JWT (Port 8088)" --> gw["api-gateway<br/>auth · rate limits · bulkheads"]
    gw -- gRPC --> inv["inventory-service<br/>atomic stock · reservations"]
    gw -- gRPC --> ord["order-service<br/>orders · saga orchestrator"]
    ord -- gRPC --> inv
    inv & ord & pay["payment-service"] & ntf["notification-worker"] <--> kafka{{"Kafka KRaft<br/>outbox → topics → inbox"}}
    inv & ord & pay & ntf --> pg[("PostgreSQL 18<br/>schema per service")]
    gw & inv --> redis[("Redis 8<br/>cache · token buckets")]
```

### Architectural Principles:
* **Strict Hexagonal Architecture (Ports & Adapters):** Pure Java domain core, use cases as plain classes, and framework-independent adapters. Architectural boundaries and package isolation are enforced automatically by **ArchUnit** tests in every build.
* **Database Isolation (Schema-per-Service):** Each microservice owns an isolated schema (`inventory`, `ordering`, `payment`, `notification`) with dedicated database credentials. Microservices never join tables across schemas; communication occurs strictly via versioned Protobuf contracts over gRPC or Kafka events.
* **Orchestrated Saga Pattern:** The Order Service acts as the saga orchestrator. When checkout begins, it coordinates payment processing, stock confirmation, and compensation rollbacks across distributed boundaries:
  ```
  [Order Created] ➔ PENDING_PAYMENT
       │
       ├─ PaymentSucceeded ➔ ConfirmReservation ➔ ReservationConfirmed (stock SOLD) ➔ CONFIRMED
       │
       ├─ PaymentFailed / PaymentTimedOut ➔ CANCELLED + ReleaseReservation (stock AVAILABLE again)
       │
       └─ paid, but the reservation had expired ➔ REFUND_PENDING ➔ RefundPayment ➔ REFUNDED
  ```
* **Transactional Outbox & Idempotent Inbox:** All state changes and domain events are written atomically within the same local database transaction. A dedicated background relay queries unpublished outbox records using `FOR UPDATE SKIP LOCKED` and publishes them to Kafka. Consumers verify incoming event UUIDs against an inbox table before processing, so at-least-once delivery has an exactly-once effect.
* **BOLA Defense (OWASP API Security Top 10 #1):** Object ownership is strictly verified at the service domain layer. If a user attempts to access an order or reservation belonging to another customer, the API returns **404 Not Found** instead of 403 Forbidden to prevent resource enumeration and attacker discovery.

---

## 📈 Observability & Operational Verification

### 1. Grafana System Overview Dashboard
Real-time monitoring of RED metrics (Rate, Errors, Duration), JVM heap and thread utilization, connection pool wait queues, and gRPC downstream latencies:

![Grafana System Overview](docs/assets/grafana-system-overview.png)

### 2. Grafana Business Invariants & Stock Conservation
Real-time mathematical audit verifying that `available + reserved + sold = total` across all active products, tracking outbox queue depth, saga completion ratios, and expired reservation cleanups:

![Grafana Business Invariants](docs/assets/grafana-business-invariants.png)

### 3. Kafka UI Topic & Consumer Lag Inspection
Inspect partitions, event schemas, offset commits, and consumer lag across all asynchronous channels:

![Kafka UI Event Topics](docs/assets/kafka-ui-topics.png)

---

## ⚡ Quick Start Guide

### Prerequisites
* **Docker Desktop** (running on Windows, macOS, or Linux)
* **Python 3.10+** (for generating local dev tokens)
* **JDK 21+** (only to build or run services outside Docker; Maven comes with the `./mvnw` wrapper)

### 1. Start the Complete Platform
Clone the repository and launch the full stack (all 5 microservices, PostgreSQL 18, Redis 8, Kafka KRaft, Observability LGTM, and Kafka UI):

```bash
cp .env.example .env    # publishes the gateway on port 8088 (without it: 8080)
# Starts all containers with health checks and wait conditions
docker compose --profile apps --profile tools up -d --build --wait
```

### 2. Open the Interactive Showcase
Open your browser to:
👉 **[http://localhost:8088/](http://localhost:8088/)**

Click **Run Step 1** through **Run Step 8** inside the accordion to experience the full operational flow!

### 3. Rebuild After a Code Change

#### Option A: Rebuild only the service you modified (fastest)
If you only changed code in one microservice (e.g. `api-gateway`, `inventory-service`, `order-service`):
```bash
docker compose --profile apps up -d --build <service-name>

# Examples:
docker compose --profile apps up -d --build api-gateway
docker compose --profile apps up -d --build inventory-service
```
*PostgreSQL, Redis, Kafka, Grafana, and all other services stay completely running without losing any state or data!*

#### Option B: Rebuild all services with changes
If you changed shared modules (`libs/proto`, `libs/event-schemas`, `libs/messaging`):
```bash
docker compose --profile apps --profile tools up -d --build --wait
```
Docker Compose checks build caches, rebuilds only the invalidated layers, and restarts only the modified containers.

---

## 🧪 Comprehensive Testing Matrix

StockForge is verified by an automated test suite across all layers of the testing pyramid:

```bash
# Run all tests, linting, architecture rules, and formatting checks:
./mvnw verify
```

| Test Suite | Technologies | Verification Scope |
| :--- | :--- | :--- |
| **Domain & Use-Case Unit Tests** | JUnit 6, AssertJ, Mockito | Pure Java business logic, state machine transitions, validation invariants, and idempotent replays. |
| **Property-Based Invariant Tests** | jqwik | Mathematical verification that inventory conservation laws hold under pseudo-randomized operation sequences. |
| **Architecture Rules** | ArchUnit | Strict enforcement of hexagonal architecture: no framework leakage into domain core, no direct cross-service dependencies. |
| **Contract & Schema Tests** | Protobuf, Buf CLI, golden JSON files | Golden contract verification and backward-compatibility checking across gRPC APIs and Kafka event schemas. |
| **Testcontainers Integration Tests** | Testcontainers, PostgreSQL 18, Kafka 4, Redis 8 | End-to-end API flows, database constraints, outbox relaying, dead-letter topic routing, and multi-threaded race conditions (32 threads, 400 attempts, 100 units). |
| **Chaos & Fault-Injection Tests** | Toxiproxy | Redis outage, database network partition, Kafka broker pause, and graceful shutdown with a request in flight. |
| **SLO & Alert Rule Tests** | promtool | Unit testing Prometheus alerting rules and multi-window burn-rate SLO calculations. |
| **Load & Contention Benchmarks** | Grafana k6 (`load-tests/`) | Smoke, flash-sale contention, checkout saga under load, traffic spikes, and endurance soak tests under open-model arrival rates. |
| **Automated Invariant Audit** | PostgreSQL, SQL Scripts | Validates that all database invariants hold after every load run (`scripts/verify-invariants.sh`, or `.ps1` in PowerShell). |

---

## 📋 Public REST API Reference (API Gateway)

All shopper requests pass through the API Gateway, which enforces JWT validation, token-bucket rate limiting, and request correlation tracing:

| HTTP Method | Path | Auth / Role | Description & Operational Behavior |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/products` | Public | Product catalog with keyset pagination (`nextCursor`). |
| `GET` | `/api/v1/products/{id}` | Public | Product detail with an `ETag`. Cache-aside in Redis with single-flight stampede protection. |
| `GET` | `/api/v1/products/{id}/availability` | Public | Stock availability, cached for about two seconds and then labelled `approximate`. Returns **304 Not Modified** when `If-None-Match` still matches. |
| `POST` | `/api/v1/reservations` | Customer | Reserves stock atomically. Requires `Idempotency-Key`. Returns `201 Created`, `409 Conflict` (sold out), or `429 Too Many Requests`. |
| `GET` | `/api/v1/reservations/{id}` | Customer | Retrieves reservation details. Enforces owner authorization (returns `404` to non-owners). |
| `POST` | `/api/v1/reservations/{id}/cancel` | Customer | Manually cancels an active reservation and releases held stock. |
| `POST` | `/api/v1/orders` | Customer | Initiates checkout saga. Returns **`202 Accepted`** with `Location` header; payment executes asynchronously. |
| `GET` | `/api/v1/orders` | Customer | The caller's own orders, newest first, with keyset pagination. |
| `GET` | `/api/v1/orders/{id}` | Customer | Polls order status and full audit history (`order_status_history`). Protected against BOLA attacks. |
| `POST` | `/api/v1/admin/products` | `ADMIN` | Creates new catalog products with initial stock buckets. Audited and validated against ISO currencies. |
| `POST` | `/api/v1/admin/products/{id}/stock-adjustments` | `ADMIN` | Adjusts warehouse inventory levels with audit logging and invariant checks. |
| `POST` | `/api/v1/admin/dead-letters/{topic}/replay` | `ADMIN` | Replays messages from a dead-letter topic to their original topic after the cause is fixed. |

*All error responses adhere to **RFC 9457 Problem Details** (`application/problem+json`) with standardized error URIs and distributed trace IDs ([docs/api/problems.md](docs/api/problems.md)).*

---

## 📁 Repository Structure

```
StockForge/
├── services/
│   ├── api-gateway/            # Spring MVC on virtual threads, JWT auth, rate limiting, OpenAPI
│   ├── inventory-service/      # Atomic stock reservations, gRPC server, PostgreSQL schema, outbox relay
│   ├── order-service/          # Order lifecycle, saga state machine orchestrator, compensation handlers
│   ├── payment-service/        # Idempotent payment gateway simulator, timeout handlers, refund workers
│   └── notification-worker/    # Event-driven consumer for order confirmations and cancellation alerts
├── libs/
│   ├── proto/                  # Protobuf contracts for internal high-performance gRPC communication
│   ├── event-schemas/          # Event and command records for Kafka, with golden-file contract tests
│   └── messaging/              # Spring Boot auto-configuration: outbox, inbox, retries, dead letters
├── web/                        # Lightweight single-page interactive showcase dashboard (HTML/JS)
├── load-tests/                 # Grafana k6 scenarios (smoke, flash-sale, checkout, contention, soak)
├── observability/              # Prometheus alert rules, recording rules, and Grafana dashboard definitions
├── database/                   # Roles, schemas and seed scripts (each service owns its Flyway migrations)
├── docs/                       # Architectural diagrams (C4), ADRs, benchmarks, postmortems, and security reviews
└── scripts/                    # dev-token.py, invariant validators, traffic generator, demo/ (engineering proof + GIF recorders)
```

---

## 📚 In-Depth Engineering Documentation

* [Architectural Design & C4 Diagrams](docs/architecture/README.md) — Comprehensive context, container, and sequence diagrams for all checkout workflows.
* [Architecture Decision Records (ADRs)](docs/decisions/README.md) — 14 documented architectural decisions (schema-per-service, outbox polling, fail-open rate limiting).
* [Benchmark Reports & Performance Analysis](docs/benchmarks/README.md) — Hardware specifications, locking strategy comparisons, and virtual thread profiling.
* [Incident Postmortems](docs/postmortems/README.md) — Case studies of seven real defects discovered and resolved during development.
* [Security Assessment (OWASP Top 10)](docs/security.md) — Complete threat model mapping vulnerabilities (BOLA, rate limiting, injection) to defensive controls.
* [SLO Definitions & Runbooks](docs/observability/slos.md) — Production service-level objectives, multi-window error budget burn-rate alerts, and on-call runbooks.
* [Running & Testing Guide](RUNNING_AND_TESTING_GUIDE.md) — Hands-on step-by-step testing manual and CLI recipes.

---

## 🛠️ Technology Stack Summary

* **Core Backend:** Java 21 (Virtual Threads), Spring Boot 4.1.4, Spring Security, Spring JDBC (`JdbcClient`), gRPC Java
* **Data Storage & Messaging:** PostgreSQL 18.6, Flyway, Redis 8.8, Apache Kafka 4.3.1 (KRaft Mode)
* **Resilience & Governance:** Resilience4j (circuit breakers, bulkheads), Redis token bucket (Lua), transactional outbox
* **Observability & Telemetry:** Micrometer, OpenTelemetry, Prometheus, Grafana LGTM, Grafana Tempo, Kafka UI
* **Quality Assurance:** JUnit 6, Testcontainers, Toxiproxy, ArchUnit, jqwik, Error Prone, Spotless, Grafana k6

---

## 📄 License
No license has been chosen yet, so all rights are reserved by the author.
