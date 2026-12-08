// k6 load test for the cached product search.
//
// Run (with the stack up and at least one product named "Wireless Headphones"; set
// app.seed.enabled=true to get demo data):
//   k6 run perf/search.js
//   k6 run -e BASE_URL=http://localhost:8080 -e PRODUCT="USB-C Hub" perf/search.js
//
// When you quote a number from this on your resume, also state: machine, 20 VUs, 30s, the
// products count in the DB, and that the same query repeats (so the cache hit rate is high by design).
import http from 'k6/http';
import { check } from 'k6';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const PRODUCT = __ENV.PRODUCT || 'Wireless Headphones';

export const options = {
  vus: 20,
  duration: '30s',
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<200'],
  },
};

export default function () {
  const res = http.get(`${BASE}/api/products/${encodeURIComponent(PRODUCT)}`);
  check(res, { 'status is 200': (r) => r.status === 200 });
}
