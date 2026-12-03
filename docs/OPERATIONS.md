# Operating FlashGuard Inventory

## Ports

| Port | Serves | Exposure |
|---|---|---|
| 8080 (`server.port`) | The API only. `/actuator/*` returns `404` here. | Behind your gateway or load balancer |
| 8081 (`management.server.port`, env `MANAGEMENT_SERVER_PORT`) | `/actuator/health`, `/actuator/info`, `/actuator/prometheus` | Internal only: probes and Prometheus. Never route it publicly. |

No other Actuator endpoints are exposed: `env`, `beans`, `configprops`, `heapdump`, `threaddump`, `loggers`, `mappings`, `metrics` and `shutdown` return `404` on both ports.

## Health checks

| Endpoint | Contents | Use it for |
|---|---|---|
| `GET /actuator/health/liveness` | JVM and application state only | Restart decisions (Kubernetes liveness probe) |
| `GET /actuator/health/readiness` | Application state and the **database** | Load-balancer rotation (readiness probe); the Docker `HEALTHCHECK` uses this on port 8081 |
| `GET /actuator/health` | All components, including `db` and `redis`, with no details | Dashboards and diagnosis |

Redis is deliberately **not** part of readiness. In the default `PROCEED` mode the service still sells correctly without Redis, so a Redis outage must not take every instance out of rotation. Alert on `redis` being `DOWN`, or on `flashguard_lock_acquire_seconds_count{outcome="redis_unavailable"}` rising, instead.

## Metrics

Prometheus scrapes `GET /actuator/prometheus` on the management port (`app:8081` in Compose). Every series carries the tag `application="flashguard-inventory"`.

| Metric (Prometheus name) | Type | Tags | Meaning |
|---|---|---|---|
| `flashguard_purchases_total` | counter | `outcome` | `created`, `replayed`, `insufficient_stock`, `unavailable`, `not_found`, `busy`, `lock_unavailable`, `conflict`, `limit_exceeded`, `idempotency_conflict`, `error` |
| `flashguard_lock_acquire_seconds` | timer (histogram) | `outcome` | Time to obtain the product lock: `acquired`, `busy`, `redis_unavailable`, `interrupted` |
| `flashguard_lock_held_seconds` | timer (histogram) | — | Time from acquiring the lock to releasing it, which bounds per-product throughput |
| `flashguard_lock_lease_expired_total` | counter | — | Leases that ran out before release. Should be zero; if it isn't, raise `flashguard.lock.lease-time` |
| `flashguard_purchase_retries_total` | counter | — | Optimistic-conflict retries |
| `http_server_requests_seconds` | timer | `uri`, `method`, `status` | Spring MVC request latency |
| `hikaricp_connections_active` / `_pending` | gauge | `pool="flashguard-db"` | Connection-pool saturation |

Metrics are never tagged with product or customer ids, which keeps the number of time series bounded.

`docker compose --profile observability up -d` starts Prometheus (http://localhost:9090) and Grafana (http://localhost:3000; user `admin`, password from `GRAFANA_ADMIN_PASSWORD`). The **FlashGuard Inventory - Overview** dashboard is provisioned automatically from `ops/grafana/dashboards/flashguard-overview.json`.

## Logging

- **Default:** human-readable console logs; `com.flashguard` logs at `INFO`.
- **Structured JSON:** set `LOGGING_STRUCTURED_FORMAT_CONSOLE` to `ecs`, `gelf` or `logstash` (a Spring Boot 3.4+ feature).
- **What is logged:**
  - `WARN` when Redis is unavailable and a purchase continues without the lock.
  - `WARN` when a lock lease expired before release, or when releasing a lock failed.
  - `ERROR` with a stack trace for unexpected exceptions. The HTTP response never contains the exception message.
- Expected outcomes (sold out, busy, validation) are counted in metrics rather than logged, so a flash sale does not flood the logs.

## Configuration reference

Every property can be set as an environment variable (Spring Boot relaxed binding, for example `flashguard.lock.wait-time` becomes `FLASHGUARD_LOCK_WAIT_TIME`). Invalid values stop startup with a message that names the property.

| Property | Default | Notes |
|---|---|---|
| `spring.datasource.url` / `.username` / `.password` | none (required) | JDBC URL of a MySQL 8.0.16+ database |
| `spring.datasource.hikari.maximum-pool-size` | `10` | |
| `flashguard.redis.address` | `redis://localhost:6379` | Use `rediss://` for TLS |
| `flashguard.redis.username` / `.password` | empty | Redis ACL credentials |
| `flashguard.redis.database` | `0` | 0–15 |
| `flashguard.redis.timeout` / `.connect-timeout` | `1s` / `2s` | Low values make a Redis outage degrade quickly |
| `flashguard.redis.retry-attempts` / `.retry-interval` | `1` / `200ms` | Redisson command retries |
| `flashguard.redis.connection-pool-size` / `.connection-minimum-idle-size` | `32` / `4` | |
| `flashguard.lock.enabled` | `true` | `false` relies on optimistic locking alone, and Redis is not used at all |
| `flashguard.lock.wait-time` | `1500ms` | How long a buyer waits for the product lock before `503` |
| `flashguard.lock.lease-time` | `10s` | Explicit lease; keep it well above the p99 transaction time |
| `flashguard.lock.redis-failure-mode` | `PROCEED` | `PROCEED` or `REJECT` |
| `flashguard.lock.retry-after` | `1s` | Value of the `Retry-After` header on `503` responses |
| `flashguard.purchase.max-quantity-per-order` | `5` | 1–1000 |
| `flashguard.purchase.max-attempts` | `4` | Transactional attempts per purchase |
| `flashguard.purchase.backoff-initial` / `.backoff-max` | `10ms` / `100ms` | Full-jitter exponential backoff between attempts |
| `flashguard.http.max-request-body-size` | `16KB` | Larger bodies get `413 PAYLOAD_TOO_LARGE`. A declared `Content-Length` is checked before reading; chunked bodies are counted while being read. |
| `management.server.port` | `8081` | Management (Actuator) port |
| `spring.jackson.deserialization.fail-on-trailing-tokens` | `true` | Content after the JSON value is rejected (`400`), which also makes the size limit apply to the whole body |

## Database migrations

Flyway applies `src/main/resources/db/migration/V*__*.sql` at startup, and Hibernate then validates the entity mapping (`ddl-auto=validate`). To change the schema, add a new `V2__...sql` file; never edit an applied migration. The integration tests run every migration against a real MySQL 8.4 container.

## Shutdown

Graceful shutdown is enabled. In-flight requests get up to 20 s to complete, and the Redisson client is shut down after the web server stops.
