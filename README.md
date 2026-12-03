# FlashGuard Inventory

**A flash-sale inventory backend that never oversells, even when thousands of buyers hit "buy" at the same moment.**

Conceived and maintained by **Puja Debnath**. The code was written with AI assistance, and the design builds on [`flash-sale-inventory-lock`](https://github.com/Amit23ds/flash-sale-inventory-lock) by Amit Kumar Yadav; see [PROVENANCE.md](PROVENANCE.md).

> **Deployment status: not ready for public deployment.** The API has no authentication or authorization yet (see [Security](#security)). Run it locally or on a trusted network only.

---

## Overview

In a flash sale, many requests read the same stock level within milliseconds. Without proper concurrency control, several of them see the last unit as available and the shop sells more than it has.

FlashGuard Inventory is a Spring Boot service that sells limited stock safely. It aims to:

- **Never oversell.** Stock can never go below zero, under any interleaving of requests.
- **Write all or nothing.** A purchase decrements stock and records the order together, or changes nothing.
- **Fail fast under contention.** Buyers get a quick, retryable answer instead of an unbounded queue.
- **Keep selling when Redis is down.** The distributed lock is a performance aid, not a correctness requirement.
- **Be observable and verifiable.** Metrics, dashboards, and tests that check the persisted state, not just HTTP codes.

## Features

- **Product management:** create, list (paged) and get products; restock them; switch a product between `ACTIVE` and `INACTIVE`.
- **Purchases:** buy one or more units, with a configurable per-order limit (default 5).
- **No oversell:**
  - a database transaction plus a JPA `@Version` compare-and-set on every stock change;
  - a MySQL `CHECK (stock_quantity >= 0)` constraint as the last line of defence.
- **Supplementary per-product Redis lock (Redisson):**
  - an explicit lease, released only by its owner;
  - `503 + Retry-After` when busy;
  - a configurable policy for when Redis is unavailable.
- **Retries:** bounded, jittered exponential backoff on optimistic-lock conflicts.
- **Idempotent purchases:** through an `Idempotency-Key` header, unique per customer.
- **Consistent errors:** RFC 9457 `application/problem+json` bodies with stable `code` values and `urn:flashguard:problem:*` types; internal errors never leak details.
- **Request hardening:** a configurable request-body limit (default 16 KB, `413` above it), with trailing content after the JSON value rejected.
- **Schema migrations:** Flyway, with Hibernate validating the mapping at startup.
- **Operations:**
  - a separate management port (8081) for health, info and Prometheus; the API port serves no Actuator endpoints;
  - liveness and readiness probes, plus a Redis health indicator kept outside readiness;
  - Prometheus metrics, a provisioned Grafana dashboard and optional JSON logs;
  - a k6 load test that checks the no-oversell invariant.

## Architecture

```mermaid
flowchart LR
    Client -->|HTTP| API[Controllers<br/>validation, problem+json]
    API --> PS[PurchaseService<br/>limit, lock, retries]
    PS -->|tryLock / unlock| Redis[(Redis<br/>lock keys only)]
    PS --> TX[PurchaseTransaction<br/>one DB transaction per attempt]
    TX -->|"UPDATE product ... AND version=?<br/>INSERT purchase_order"| MySQL[(MySQL 8.4<br/>Flyway schema)]
    API --> CS[CatalogService] --> MySQL
    PS -.-> Metrics[Micrometer] -.-> Prom[Prometheus] -.-> Grafana
```

The key design decisions:

- **The database guarantees correctness.** Every stock change is a version-checked UPDATE inside a transaction, and the schema forbids negative stock.
- **Redis is supplementary.** The per-product lock serializes buyers so that they rarely collide on the version check. If it's lost, expires or is disabled, stock is still correct.
- **The lock is taken outside the transaction.** Waiting buyers never hold a database connection, and each retry is a fresh transaction.
- **Writes happen in a deliberate order.** The stock UPDATE is flushed before the order INSERT, so a lost race fails before any order exists. It also makes the foreign key from orders to products deadlock-safe.

[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) has sequence diagrams, the full guarantee table and the consistency limitations.

## Technology stack

| Area | Technology |
|---|---|
| Language and runtime | Java 21 |
| Framework | Spring Boot 3.5.16: Web MVC, Data JPA (Hibernate 6.6), Validation, Actuator |
| Database | MySQL 8.4, Flyway migrations |
| Distributed lock | Redis 7.4, Redisson 3.52.0 |
| Observability | Micrometer, Prometheus, Grafana |
| Tests | JUnit 5, Mockito, AssertJ, Spring MockMvc, Testcontainers (MySQL, Redis), JaCoCo |
| Load test | k6 |
| Build and delivery | Maven (wrapper included), Docker, Docker Compose, GitHub Actions |

## Project structure

```
flashguard-inventory/
├── src/main/java/com/flashguard/
│   ├── FlashGuardApplication.java
│   ├── catalog/            Product entity, CatalogService, ProductController, api/ DTOs
│   ├── ordering/           PurchaseService, PurchaseTransaction, PurchaseOrder, OrderController, api/ DTOs
│   ├── locking/            InventoryLock, RedissonInventoryLock, settings, Redis health indicator
│   ├── common/error/       DomainException, ApiExceptionHandler (problem+json)
│   └── common/web/         request-body size limit (filter and settings)
├── src/main/resources/
│   ├── application.yml
│   └── db/migration/       V1__create_inventory_schema.sql, V2__scope_idempotency_key_to_customer.sql
├── src/test/java/com/flashguard/   unit and web tests (*Test), Testcontainers integration tests (it/*IT)
├── docs/               ARCHITECTURE.md, OPERATIONS.md
├── ops/                Prometheus config, Grafana provisioning and dashboard
├── load-tests/         k6 flash-sale scenario
├── .github/            CI workflow, Dependabot
├── Dockerfile, docker-compose.yml, .env.example
└── PROVENANCE.md, THIRD-PARTY-NOTICES.md, CONTRIBUTING.md
```

## Prerequisites

| To do this | You need |
|---|---|
| Run the full stack | Docker with Docker Compose v2 |
| Build and run the unit tests | JDK 21 (Maven is optional; `./mvnw` downloads Maven 3.9.11) |
| Run the integration tests | JDK 21 and a running Docker daemon |
| Run the load test outside Compose | k6 |

## Quick start (Docker Compose)

```bash
cp .env.example .env            # then replace every placeholder value
docker compose up -d --build    # app + MySQL + Redis
curl http://localhost:8081/actuator/health/readiness   # management port
```

Optional extras:

```bash
docker compose --profile observability up -d     # Prometheus :9090, Grafana :3000 (admin / GRAFANA_ADMIN_PASSWORD)
docker compose --profile loadtest run --rm k6     # flash-sale burst with an invariant check
docker compose down                               # stop (add -v to also delete the database volume)
```

All ports bind to `127.0.0.1`. The API is on 8080 and the management endpoints are on 8081. If a port is taken, set `APP_PORT`, `MANAGEMENT_PORT`, `MYSQL_PORT`, `REDIS_PORT`, `PROMETHEUS_PORT` or `GRAFANA_PORT` in `.env`. On Windows PowerShell, use `Copy-Item .env.example .env` for the first command. Compose refuses to start if a required variable is missing.

## Running without Docker for the app

Start MySQL 8.0.16+ and Redis yourself (or run `docker compose up -d db cache`), then:

Bash (Linux, macOS, Git Bash):

```bash
export SPRING_DATASOURCE_URL='jdbc:mysql://localhost:3306/flashguard'
export SPRING_DATASOURCE_USERNAME='flashguard_app'
export SPRING_DATASOURCE_PASSWORD='<your password>'
export FLASHGUARD_REDIS_ADDRESS='redis://localhost:6379'
./mvnw spring-boot:run
```

Windows PowerShell:

```powershell
$env:SPRING_DATASOURCE_URL = 'jdbc:mysql://localhost:3306/flashguard'
$env:SPRING_DATASOURCE_USERNAME = 'flashguard_app'
$env:SPRING_DATASOURCE_PASSWORD = '<your password>'
$env:FLASHGUARD_REDIS_ADDRESS = 'redis://localhost:6379'
.\mvnw.cmd spring-boot:run
```

## Configuration

| Environment variable | Default | Purpose |
|---|---|---|
| `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` | **required** | MySQL connection. If missing, startup stops with "Failed to configure a DataSource". |
| `FLASHGUARD_REDIS_ADDRESS` | `redis://localhost:6379` | Redis address (`rediss://` for TLS) |
| `FLASHGUARD_REDIS_USERNAME`, `FLASHGUARD_REDIS_PASSWORD` | empty | Redis ACL credentials |
| `FLASHGUARD_LOCK_ENABLED` | `true` | `false` runs on optimistic locking alone, without Redis |
| `FLASHGUARD_LOCK_WAIT_TIME` / `_LEASE_TIME` | `1500ms` / `10s` | Lock wait before `503`, and the lock lease |
| `FLASHGUARD_LOCK_REDIS_FAILURE_MODE` | `PROCEED` | `PROCEED` (sell without the lock) or `REJECT` (`503`) |
| `FLASHGUARD_PURCHASE_MAX_QUANTITY_PER_ORDER` | `5` | Per-order limit |
| `FLASHGUARD_PURCHASE_MAX_ATTEMPTS` | `4` | Transaction attempts on optimistic conflicts |
| `FLASHGUARD_HTTP_MAX_REQUEST_BODY_SIZE` | `16KB` | Larger request bodies get `413 PAYLOAD_TOO_LARGE` |
| `MANAGEMENT_SERVER_PORT` | `8081` | Port for `/actuator/*`. Never expose it publicly. |
| `LOGGING_STRUCTURED_FORMAT_CONSOLE` | unset | `ecs`, `gelf` or `logstash` for JSON logs |

Invalid values (for example a pool size of `0` or an address without `redis://`) stop startup with a message that names the property. [docs/OPERATIONS.md](docs/OPERATIONS.md) has the complete reference.

## API

Errors use `application/problem+json`, with a stable `code` field and context fields where useful.

### Products

| Method and path | Description | Success |
|---|---|---|
| `POST /api/products` | Create `{sku, name, initialStock, status?}` (status defaults to `ACTIVE`) | `201` + `Location` |
| `GET /api/products?page=0&size=20` | List, paged (`size` ≤ 100) | `200` |
| `GET /api/products/{id}` | Get one | `200` |
| `POST /api/products/{id}/restock` | Add stock `{quantity}` | `200` |
| `PUT /api/products/{id}/status` | Set `{status: ACTIVE or INACTIVE}` | `200` |
| `GET /api/products/{id}/sales` | Stock and order totals | `200` |

```bash
curl -s -X POST localhost:8080/api/products -H 'Content-Type: application/json' \
     -d '{"sku":"PHONE-X","name":"Phone X","initialStock":10}'
```
```json
{"id":1,"sku":"PHONE-X","name":"Phone X","stockQuantity":10,"status":"ACTIVE","available":true,"version":0,
 "createdAt":"2026-11-27T16:53:08.098063102Z","updatedAt":"2026-11-27T16:53:08.098063102Z"}
```

### Orders

| Method and path | Description | Success |
|---|---|---|
| `POST /api/orders` | Buy `{productId, customerId, quantity}`; optional `Idempotency-Key` header | `201` + `Location`, or `200` + `Idempotent-Replayed: true` |
| `GET /api/orders/{id}` | Get one order | `200` |

```bash
curl -s -X POST localhost:8080/api/orders -H 'Content-Type: application/json' \
     -H 'Idempotency-Key: checkout-7f3a91' \
     -d '{"productId":1,"customerId":"alice","quantity":2}'
```
```json
{"id":1,"productId":1,"customerId":"alice","quantity":2,"createdAt":"2026-11-27T16:53:09.031111338Z"}
```

Purchase outcomes:

| Status | `code` | When |
|---|---|---|
| `201` | — | Order created |
| `200` | — | Same customer, same `Idempotency-Key` and same request: the stored order is returned, and stock is not charged again |
| `400` | `VALIDATION_FAILED` | A field is missing or invalid; `errors[]` lists each `field` and `message` |
| `400` | `QUANTITY_LIMIT_EXCEEDED` | `quantity` is above the per-order limit (`maxQuantityPerOrder` is included) |
| `400` | `MALFORMED_REQUEST`, `INVALID_PARAMETER` | Unparseable JSON, content after the JSON value, or a bad path or query value |
| `413` | `PAYLOAD_TOO_LARGE` | The request body is larger than `flashguard.http.max-request-body-size` |
| `404` | `PRODUCT_NOT_FOUND`, `ORDER_NOT_FOUND` | Unknown id |
| `409` | `INSUFFICIENT_STOCK` | Not enough stock left (`requested` and `available` are included) |
| `409` | `PRODUCT_UNAVAILABLE` | The product is `INACTIVE` |
| `409` | `IDEMPOTENCY_KEY_REUSED` | This customer already used the key for a different request |
| `409` | `CONCURRENT_PURCHASE_CONFLICT` | Optimistic conflicts persisted for every attempt (rare while the lock is healthy); retry |
| `503` | `INVENTORY_BUSY`, `LOCK_SERVICE_UNAVAILABLE` | Lock not acquired in time, or Redis down in `REJECT` mode; retry after `Retry-After` seconds |
| `500` | `INTERNAL_ERROR` | Unexpected failure. It is logged, and its details are never returned. |

`POST /api/products/{id}/restock` returns `409 STOCK_LIMIT_EXCEEDED` (with `currentStock` and `maximumStock`) if the result would exceed the maximum stock counter (2,147,483,647). Stock is left unchanged.

**Idempotency semantics:** keys are scoped to the customer, so two customers can use the same key independently. Only successful purchases are recorded. If a request with a key fails (for example with `409 INSUFFICIENT_STOCK`), nothing is stored, and a retry with the same key runs the purchase again.

An example error:

```json
{"type":"urn:flashguard:problem:quantity-limit-exceeded","title":"Bad Request","status":400,
 "detail":"At most 5 unit(s) can be bought per order.","instance":"/api/orders",
 "code":"QUANTITY_LIMIT_EXCEEDED","requested":6,"maxQuantityPerOrder":5}
```

Operational endpoints are served **only on the management port** (8081): `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/info` and `/actuator/prometheus`. Sensitive endpoints such as `env`, `heapdump`, `beans` and `loggers` are not exposed on either port.

## Database migrations

Flyway applies [`src/main/resources/db/migration`](src/main/resources/db/migration) automatically at startup, and Hibernate then validates the entities against the schema (`ddl-auto=validate`).

- **`V1__create_inventory_schema.sql`** creates `product` and `purchase_order`, with these constraints:
  - `CHECK (stock_quantity >= 0)`;
  - a status CHECK;
  - a unique `sku`;
  - a positive-quantity CHECK;
  - a unique `idempotency_key` (replaced in V2);
  - a foreign key from orders to products;
  - indexes on `(product_id, created_at)` and `(customer_id, created_at)`.
- **`V2__scope_idempotency_key_to_customer.sql`** replaces the global key constraint with `UNIQUE (customer_id, idempotency_key)`.
- **To change the schema,** add `V3__description.sql`. Never edit a migration that has already been applied.
- **There is no seed data.** Create products through `POST /api/products`.

## Testing

```bash
./mvnw test      # unit and web-layer tests; no Docker needed
./mvnw verify    # also packages the jar, runs the Testcontainers integration tests, and enforces merged line coverage >= 85%
```

| Test | Kind | Proves |
|---|---|---|
| `ProductTest` | Unit | Stock invariants: no negative stock, inactive products, restock exactly up to and just past the maximum |
| `RequestBodyLimitFilterTest` | Unit | Bodies below and at the limit pass; one byte over is rejected before the app runs; chunked bodies are counted while reading |
| `PurchaseServiceTest` | Unit (mocks) | The lock is always released; optimistic retries and their limit; busy lock means no database work; degraded mode; per-order limit; idempotency race handling |
| `RedissonInventoryLockTest`, `RedissonHealthIndicatorTest` | Unit (mocks) | Owner-only unlock, expired lease, release failure, busy, PROCEED and REJECT modes, interruption, health status |
| `SettingsValidationTest` | Unit | Invalid settings and a missing database URL stop startup |
| `ProductControllerTest`, `OrderControllerTest` | Web (`@WebMvcTest`) | Validation, problem+json bodies and types, status codes, `Retry-After`, trailing content rejected, no internal details leaked, `404`/`405` codes |
| `SchemaMigrationIT` | MySQL | V1 and V2 are applied; CHECK, UNIQUE (including per-customer keys) and FK constraints reject bad data even through raw SQL |
| `PurchaseFlowIT` | MySQL + Redis, over HTTP | Normal purchase, insufficient stock with no side effects, inactive and missing products, quantity limits, restock, duplicate SKU; Actuator only on the management port, sensitive endpoints never exposed |
| `ConcurrentPurchaseIT` | MySQL + Redis | 64 buyers for 20 units sell exactly 20 (persisted stock 0, 20 orders, no lock left behind); mixed quantities never oversell |
| `OptimisticOnlyConcurrencyIT` | MySQL, lock disabled | `@Version` and the transaction alone prevent overselling under 48 concurrent buyers |
| `IdempotencyIT` | MySQL + Redis | Replays charge once; a reused key is rejected; 12 concurrent requests with one key create one order; different customers can share a key; a failed request is retried, not replayed |
| `HardeningIT` | MySQL + Redis, raw HTTP | Restock up to and past the maximum stock (`409`, stock unchanged); bodies below, at and above 16 KB; chunked bodies |
| `TransactionRollbackIT` | MySQL + Redis | A failure after the stock UPDATE has run rolls everything back and releases the lock |
| `LockingBehaviourIT` | MySQL + Redis | A lock held by another owner produces `503` and stays held; a stale write is rejected by the version check |
| `RedisOutageIT` | MySQL + Redis (paused) | No `5xx` and no oversell while Redis is paused; lock coordination resumes after recovery |

### Verified results

These come from local runs on 2026-12-02, in the `maven:3.9.11-eclipse-temurin-21` container with Docker available. [FINAL_RELEASE_AUDIT.md](FINAL_RELEASE_AUDIT.md) has the commands, exit codes and details. **GitHub Actions has not run for this repository yet.**

| Check | Result |
|---|---|
| `./mvnw clean verify` (JDK 21.0.9) | **Passed.** 70 unit and web tests and 38 integration tests, 0 failures. Merged coverage: 94.5% of lines (the gate is 85%), 80.3% of branches. |
| `mvnw.cmd` on Windows 11 (host JDK 26; JDK 21 is not installed there) | `-v` passed, and all 70 unit and web tests passed. Packaging then failed because the disk was full, so the integration tests have **not** been run from Windows. |
| `docker build` | Passed. Runs as UID 10001, with a readiness `HEALTHCHECK` on the management port. |
| Fresh Compose stack (78 scripted checks: 78 passed, 0 failed) | <ul><li>Compose refuses to start without the required variables.</li><li>Flyway applied V1 and V2.</li><li>The API port serves no `/actuator/*`, and sensitive endpoints are `404` on both ports.</li><li>60 parallel buyers for 25 units got 25 × `201` and 35 × `409`; SQL showed stock 0 and 25 orders.</li><li>Bodies of 16,383 and 16,384 bytes were accepted; 16,385 bytes and a 200 KB chunked body got `413`.</li><li>Restock to exactly 2,147,483,647 succeeded, and one more unit got `409` with stock unchanged.</li><li>10 concurrent identical keyed requests produced 1 order.</li><li>With Redis paused there was no `5xx` and no oversell, and locking resumed after recovery.</li></ul> |
| k6 burst (`STOCK=100`, `BUYERS=400`, 200 VUs, retrying `503`) | All 400 checks passed, with 0 of 476 requests failed. Exactly 100 orders were created; final stock 0; invariant held. |
| Trivy 0.76.2, image (vulnerability database of 2026-12-02) | Java: 2 critical (Spring WebMVC; the vulnerable features are not used, see the audit), down from 8 critical, 7 high and 10 medium before the version overrides. OS (Ubuntu 24.04): 55 medium, 15 low, no high or critical. The image is **not** vulnerability-free. |

These are correctness results, not performance benchmarks; no throughput figures are published.

## Docker deployment

The `Dockerfile` is multi-stage: Maven builds the jar, which runs as a layered jar on `eclipse-temurin:21-jre-noble` as the unprivileged user `flashguard` (UID 10001), with `HEALTHCHECK` on the management port's `/actuator/health/readiness`. The build context is an allow-list (`pom.xml` and `src/` only), so local files and secrets never enter the image.

```bash
docker build -t flashguard-inventory .
docker run --rm -p 127.0.0.1:8080:8080 -p 127.0.0.1:8081:8081 \
  -e SPRING_DATASOURCE_URL=jdbc:mysql://db-host:3306/flashguard \
  -e SPRING_DATASOURCE_USERNAME=flashguard_app -e SPRING_DATASOURCE_PASSWORD='<secret>' \
  -e FLASHGUARD_REDIS_ADDRESS=redis://redis-host:6379 \
  flashguard-inventory
```

In production, inject secrets from your platform's secret store rather than plain environment files. Put the service behind TLS, authentication and rate limiting, and keep port 8081 on an internal network.

## Concurrency guarantees and known limitations

**Guaranteed:**

- Stock is never stored negative.
- Every sold unit has exactly one order.
- A failed purchase changes nothing.
- A request with an `Idempotency-Key` is charged at most once per customer and key.

These hold with the Redis lock healthy, expired, unavailable or disabled.

**Not guaranteed, or not implemented:**

- **Fairness:** the lock does not guarantee first-come, first-served ordering.
- **Throughput:** one hot product is serialized by its lock, so its rate is bounded by about 1 / lock-hold time.
- **Reservation lifecycle:** there are no holds, carts, payments, cancellations or reservation expiry. A purchase is confirmed immediately.
- **Redis topology:** a single Redis node. A failover can briefly allow two lock holders (the database still prevents overselling).
- **Lost lock replies:** after a Redis timeout, a product can return `503` until its lock lease (10 s) expires; the smoke test observed this once, briefly, right after Redis recovered.
- **Idempotency keys** never expire, and failed requests are not recorded, so a retry runs again.

[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) explains each of these.

## Security

**Public deployment is not supported yet.** These protections are in place:

- request validation and a request-body size limit;
- problem responses that never leak internals;
- management endpoints on a separate port, with sensitive endpoints never exposed;
- a non-root container, with localhost-only ports in Compose;
- no credentials in the repository;
- a CI image scan that fails on new critical or high vulnerabilities.

These protections are **missing**:

- **No authentication or authorization.** Anyone who can reach the API port can create, restock or deactivate products, and can buy as any `customerId`. The body's `customerId` is trusted as-is.
- **No rate limiting.** Each purchase can hold a request thread for up to the lock wait (1.5 s), so a flood of requests can exhaust the server's threads.

Before exposing the service, add an identity provider. OAuth2/OIDC with Spring Security as a resource server is the intended design: an admin role for product endpoints, and `customerId` taken from the token's subject instead of the body. Also put it behind a gateway with TLS and rate limiting. Report vulnerabilities privately; see [CONTRIBUTING.md](CONTRIBUTING.md).

## Roadmap

- Authentication and authorization (Spring Security with OAuth2 resource server), with `customerId` taken from the token. This is required before any public deployment.
- Migration to Spring Boot 4.x / Spring Framework 7 (the open-source support for 3.5 / 6.2 ended on 2026-06-30).
- Reservation holds with expiry and stock restoration, for checkout and payment flows.
- Per-customer purchase limits per product.
- Expiry of idempotency keys after a retention window.
- Redis Sentinel or Cluster support, and an evaluation of Valkey.
- Stock sharding for very hot products.
- OpenAPI specification and generated API docs.

## Contributing

Contributions are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md) for the setup, the pull-request checklist and the rules that protect the inventory guarantees.

## Maintainer

**Puja Debnath** conceived the project and maintains it.

## Provenance and licensing

- **Acknowledgement:** the design follows [`flash-sale-inventory-lock`](https://github.com/Amit23ds/flash-sale-inventory-lock) by Amit Kumar Yadav: a per-product Redisson lock outside the transaction, `@Version` retries, and a degraded mode when Redis is down. That project has no license, and no files were copied from it.
- **Provenance:** written with AI assistance for this project. It is not a clean-room implementation, and a small amount of text is identical to that project or to an earlier modified copy of it; [PROVENANCE.md](PROVENANCE.md) records the details and the limits of any originality claim.
- **Third-party software:** [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md) lists dependency, container-image and tool licenses. Note the MySQL Connector/J and Hibernate terms before you distribute built jars or images.
- **License:** no license has been chosen yet. Until a `LICENSE` file is added, all rights are reserved. Choosing one is a pending decision for the maintainer; see [FINAL_RELEASE_AUDIT.md](FINAL_RELEASE_AUDIT.md).
