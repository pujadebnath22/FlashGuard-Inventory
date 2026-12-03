// FlashGuard Inventory flash-sale burst scenario for k6 (https://grafana.com/docs/k6/).
//
// Creates a product with STOCK units, sends BUYERS single-unit purchases as fast as the VUs allow
// (retrying 503 INVENTORY_BUSY up to MAX_ATTEMPTS times, honouring Retry-After), then reads the sales summary and aborts the run (non-zero exit) if the no-oversell invariant is
// broken. The thresholds are pass/fail criteria for the run, not published performance results.
//
//   docker compose --profile loadtest run --rm k6                      (inside the compose stack)
//   k6 run -e BASE_URL=http://localhost:8080 load-tests/k6/flash-sale.js   (local k6 binary)
import http from 'k6/http';
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import { Counter } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const STOCK = parseInt(__ENV.STOCK || '100', 10);
const BUYERS = parseInt(__ENV.BUYERS || '400', 10);
// A well-behaved client retries 503 INVENTORY_BUSY after the Retry-After delay.
const MAX_ATTEMPTS = parseInt(__ENV.MAX_ATTEMPTS || '5', 10);
const JSON_HEADERS = { 'Content-Type': 'application/json' };

const ordersCreated = new Counter('flashguard_orders_created');
const ordersRejected = new Counter('flashguard_orders_rejected');
const busyRetries = new Counter('flashguard_busy_retries');

// 409 (sold out) and 503 (busy, retry later) are expected business outcomes, not failures.
http.setResponseCallback(http.expectedStatuses(200, 201, 409, 503));

export const options = {
  scenarios: {
    burst: {
      executor: 'shared-iterations',
      vus: Math.min(BUYERS, 200),
      iterations: BUYERS,
      maxDuration: '5m',
    },
  },
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate==0'],
  },
};

export function setup() {
  const sku = `K6-${Date.now()}`;
  const res = http.post(`${BASE_URL}/api/products`,
    JSON.stringify({ sku, name: 'k6 flash-sale item', initialStock: STOCK }), { headers: JSON_HEADERS });
  if (res.status !== 201) {
    exec.test.abort(`could not create product: HTTP ${res.status} ${res.body}`);
  }
  return { productId: res.json('id') };
}

export default function (data) {
  const body = JSON.stringify({ productId: data.productId, customerId: `k6-${exec.scenario.iterationInTest}`, quantity: 1 });
  let res;
  for (let attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
    res = http.post(`${BASE_URL}/api/orders`, body, { headers: JSON_HEADERS, tags: { name: 'POST /api/orders' } });
    if (res.status !== 503 || attempt === MAX_ATTEMPTS) {
      break;
    }
    busyRetries.add(1);
    sleep(parseInt(res.headers['Retry-After'] || '1', 10));
  }
  check(res, { 'final status is 201, 409 or 503': (r) => [201, 409, 503].includes(r.status) });
  if (res.status === 201) {
    ordersCreated.add(1);
  } else {
    ordersRejected.add(1);
  }
}

export function teardown(data) {
  const summary = http.get(`${BASE_URL}/api/products/${data.productId}/sales`).json();
  console.log(`sales summary: ${JSON.stringify(summary)}`);
  const consistent = summary.stockQuantity >= 0
    && summary.unitsSold === STOCK - summary.stockQuantity
    && summary.ordersPlaced === summary.unitsSold;
  if (!consistent) {
    exec.test.abort(`inventory invariant violated: ${JSON.stringify(summary)}`);
  }
}
