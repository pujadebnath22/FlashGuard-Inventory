# Load tests

[`k6/flash-sale.js`](k6/flash-sale.js) simulates a flash-sale burst with [k6](https://grafana.com/docs/k6/):

1. **setup** creates a product with `STOCK` units.
2. **default** sends `BUYERS` single-unit purchases from up to 200 virtual users at once. Like a well-behaved client, each buyer retries `503 INVENTORY_BUSY` after the `Retry-After` delay, for up to `MAX_ATTEMPTS` attempts in total (default `5`). Retries are counted in `flashguard_busy_retries`.
3. **teardown** reads `GET /api/products/{id}/sales` and **aborts the run with a non-zero exit code** if `stockQuantity < 0`, `unitsSold != STOCK - stockQuantity`, or `ordersPlaced != unitsSold`.

`409` (sold out) and `503` (still busy after `MAX_ATTEMPTS`) count as expected final responses. Any other status fails the `checks` threshold.

| Variable | Default | Meaning |
|---|---|---|
| `BASE_URL` | `http://localhost:8080` | API base URL (`http://app:8080` inside Compose) |
| `STOCK` | `100` | Units created for the test product |
| `BUYERS` | `400` | Purchases sent (one unit each) |
| `MAX_ATTEMPTS` | `5` | Attempts per buyer when the answer is `503` |

## Run inside the Compose stack

```bash
cp .env.example .env              # once, then edit the values
docker compose up -d --build
docker compose --profile loadtest run --rm k6
K6_STOCK=500 K6_BUYERS=2000 K6_MAX_ATTEMPTS=5 docker compose --profile loadtest run --rm k6
```

## Run with a local k6 binary

```bash
k6 run -e BASE_URL=http://localhost:8080 -e STOCK=100 -e BUYERS=400 load-tests/k6/flash-sale.js
```

## Reading the results

k6 prints request counts, the `flashguard_orders_created`, `flashguard_orders_rejected` and `flashguard_busy_retries` counters, and latency percentiles. With the default settings, `flashguard_orders_created` should equal `STOCK`. If buyers give up after `MAX_ATTEMPTS` busy answers, some stock can remain unsold; the no-oversell invariant still holds.

This repository publishes no throughput or latency figures. Numbers depend heavily on hardware, Docker resource limits and whether k6 shares a machine with the service. If you publish results, record that environment alongside them.
