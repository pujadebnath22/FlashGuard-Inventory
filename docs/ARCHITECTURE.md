# FlashGuard Inventory: architecture and consistency guarantees

This document explains how a purchase is processed, which mechanism guarantees what, and where the guarantees stop.

## Components

```mermaid
flowchart TB
    subgraph app [FlashGuard Inventory - Spring Boot]
        OC[OrderController] --> PS[PurchaseService<br/>not transactional]
        PC[ProductController] --> CS[CatalogService<br/>@Transactional]
        PS --> IL{{InventoryLock}}
        PS --> PT[PurchaseTransaction<br/>TransactionTemplate]
        IL -.-> RIL[RedissonInventoryLock]
        IL -.-> DIL[DisabledInventoryLock]
        PT --> PR[(ProductRepository)]
        PT --> OR[(PurchaseOrderRepository)]
        CS --> PR
        EH[ApiExceptionHandler<br/>RFC 9457 problems]
    end
    RIL -->|tryLock / unlock| Redis[(Redis 7)]
    PR --> MySQL[(MySQL 8.4<br/>Flyway schema)]
    OR --> MySQL
    app -->|management port 8081<br/>/actuator/prometheus| Prom[Prometheus] --> Graf[Grafana]
```

| Package | Responsibility |
|---|---|
| `com.flashguard.catalog` | `Product` entity and its invariants, product CRUD (`CatalogService`, `ProductController`), DTOs in `catalog.api` |
| `com.flashguard.ordering` | Purchase coordination (`PurchaseService`), the transactional unit (`PurchaseTransaction`), orders, idempotency, order queries; DTOs in `ordering.api` |
| `com.flashguard.locking` | `InventoryLock` abstraction, the Redisson implementation, the disabled implementation, Redis settings and the health indicator |
| `com.flashguard.common.error` | `DomainException` base class and the global `ApiExceptionHandler` |

## The purchase path

```mermaid
sequenceDiagram
    participant C as Client
    participant S as PurchaseService
    participant L as InventoryLock (Redis)
    participant T as PurchaseTransaction
    participant DB as MySQL
    C->>S: POST /api/orders
    S->>S: quantity <= max-quantity-per-order?
    S->>L: tryLock(product, wait 1.5 s, lease 10 s)
    alt lock busy
        L-->>S: not acquired
        S-->>C: 503 INVENTORY_BUSY + Retry-After
    else Redis down (PROCEED mode)
        L-->>S: degraded handle (no lock)
    end
    loop up to max-attempts
        S->>T: execute (new transaction)
        T->>DB: SELECT order by (customer, idempotency key) (if given)
        T->>DB: SELECT product
        T->>T: product.withdraw(quantity)
        T->>DB: UPDATE product ... WHERE id=? AND version=?  (flush)
        T->>DB: INSERT purchase_order  (flush)
        T->>DB: COMMIT
        Note over S,T: version mismatch -> rollback, jittered backoff, retry
    end
    S->>L: unlock (only if still owner)
    S-->>C: 201 Created / 200 replay / 409 / 404
```

### Why the steps are in this order

1. **Lock outside the transaction.** `PurchaseService` is not transactional. A request waiting for the lock, or backing off between retries, holds no database connection, so a queue of buyers for one hot product cannot exhaust the connection pool.
2. **A fresh transaction per attempt.** Each retry re-reads committed stock instead of reusing a stale persistence context.
3. **Flush the product UPDATE before the order INSERT.** A lost race fails at the UPDATE, before any order row exists. The INSERT's foreign-key check then runs against a product row this transaction already holds exclusively, so there is no shared-to-exclusive lock upgrade that could deadlock two buyers.
4. **Release after commit or rollback.** The next lock holder always reads the committed result.

## What guarantees correctness

| Mechanism | Guarantees | Does not guarantee |
|---|---|---|
| **Database transaction** (`PurchaseTransaction`) | The stock decrement and the order insert commit together or not at all | — |
| **JPA `@Version` on `product`** | Two transactions that read the same stock cannot both write it: the second UPDATE matches zero rows and its transaction rolls back | Fairness, or that a particular buyer wins |
| **`CHECK (stock_quantity >= 0)`** | Stock can never be stored negative, even by SQL that bypasses the application | — |
| **`UNIQUE (customer_id, idempotency_key)`** | At most one order per customer and key, even when retries race | Idempotency for requests sent without a key |
| **Redisson per-product lock** | *Supplementary.* Buyers of one product are usually served one at a time, so they rarely collide on the version check and rarely see `CONCURRENT_PURCHASE_CONFLICT` | Correctness. The lock can expire, be unavailable, or be disabled, and stock is still correct because of the rows above |

**The no-oversell invariant:** for every product, `stock_quantity >= 0` and `initial stock + restocked units = stock_quantity + SUM(purchase_order.quantity)`. The integration tests check it after concurrent bursts, both with the lock enabled and with it disabled (`OptimisticOnlyConcurrencyIT`).

## Locking details

- **Key:** `flashguard:lock:product:{productId}`.
- **Explicit lease (default 10 s), no watchdog.** If a transaction outlives the lease, the lock expires early; the `@Version` check still rejects any stale write. The handle then logs a warning and increments `flashguard.lock.lease.expired`.
- **Owner-only release.** Redisson stores the owner as client id plus thread id. `close()` calls `unlock()` only after `isHeldByCurrentThread()` confirms ownership, so an expired holder never releases a lock that another request now owns. Release failures are logged and swallowed, because the transaction has already finished.
- **Wait time (default 1.5 s).** After that the request fails fast with `503 INVENTORY_BUSY` and `Retry-After`, instead of queueing without bound.
- **Redis failure mode** (`flashguard.lock.redis-failure-mode`):
  - `PROCEED` (default): the purchase continues without the lock. It stays correct, but under contention more buyers receive `409 CONCURRENT_PURCHASE_CONFLICT`.
  - `REJECT`: the purchase fails with `503 LOCK_SERVICE_UNAVAILABLE`.
- **Lazy connection.** Redisson connects on first use, so the service can start while Redis is down.

## Consistency between Redis and MySQL

Redis holds only short-lived lock keys. It never stores stock or orders, so there is nothing to reconcile between Redis and MySQL, and losing Redis data cannot corrupt inventory.

## Retries

On `ObjectOptimisticLockingFailureException`, the whole transaction is retried up to `max-attempts` (default 4). Between attempts there is a random pause in `[0, min(backoff-max, backoff-initial * 2^(attempt-1))]`, which is full-jitter exponential backoff. When the attempts are exhausted, the request gets `409 CONCURRENT_PURCHASE_CONFLICT` and nothing has been written.

## Idempotency

`POST /api/orders` accepts an optional `Idempotency-Key` header (8–80 characters from `A-Za-z0-9._:-`):

- **Keys are scoped to the customer** (`UNIQUE (customer_id, idempotency_key)`, migration V2). The same key sent by two customers means two independent requests, and one customer's key reveals nothing about another's.
- The first successful request with a key creates the order (`201`).
- A repeat from the same customer with the same key, product and quantity returns the stored order with `200` and `Idempotent-Replayed: true`. Stock is not charged again.
- The same customer and key with a different payload returns `409 IDEMPOTENCY_KEY_REUSED`.
- **Only successes are recorded.** A request that fails (for example `409 INSUFFICIENT_STOCK`) stores nothing, so retrying it with the same key runs the purchase again. That is intended for a flash sale, where stock may be restocked, but it differs from APIs that cache error responses.
- Concurrent requests with the same customer and key: the lookup runs inside the transaction, and if two still race, the unique index lets exactly one commit and the loser returns that order.

## Known limitations

- **Single hot product throughput** is bounded by roughly 1 / lock-hold time, however many instances run. This repository publishes no throughput figures; measure with `load-tests/` on your own hardware.
- **No reservation hold or expiry.** A purchase is confirmed immediately. There is no cart, payment step, cancellation or stock restoration.
- **No authentication or authorization (deployment blocker).** `customerId` is trusted from the request body, and product administration is open. See the README's Security section; public deployment is not supported until this is added.
- **Restock and status changes are not retried.** If they race with purchases they return `409 CONCURRENT_UPDATE`, and the caller retries.
- **Single Redis node.** Redisson is configured for a single server. A Redis failover can briefly allow two lock holders; the database still prevents overselling.
- **Lost lock reply.** If Redis grants a lock but the reply is lost to a timeout, that product's buyers may receive `503` until the lease expires (10 s by default).
- **Idempotency keys are kept forever.** There is no key expiry job.
- **Request limits.** Bodies over `flashguard.http.max-request-body-size` (16 KB) are rejected with `413`, but there is no rate limiting; put a gateway in front for that.
