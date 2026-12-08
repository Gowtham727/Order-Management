# E-Commerce Backend

![CI](https://github.com/Gowtham727/ecommerse_redis_project/actions/workflows/ci.yml/badge.svg)

A Spring Boot backend for a small shop, with a React (Vite) frontend. The interesting part is not the
CRUD: it is keeping **orders correct** when requests arrive at the same time or are retried.

| Problem | How it is handled | Proof |
|---|---|---|
| Two buyers race for the last item | One atomic MongoDB update: `stock = stock - n WHERE stock >= n` | `OrderConcurrencyTest`: 50 threads, 10 units, exactly 10 orders succeed |
| Client retries a request (timeout, double click) | `Idempotency-Key` header, stored in Redis with `SET NX` | `IdempotencyServiceTest`, `OrderServiceTest` |
| Payment fails after stock was reserved | Stock is released, order marked `PAYMENT_FAILED` | `OrderServiceTest`, `OrderConcurrencyTest` |
| Same order cancelled twice at once | Conditional status update; only the winner returns stock | `OrderConcurrencyTest` (20 parallel cancels, stock restored once) |
| Stale search results after a product change | Versioned cache keys, version bumped on save | `ProductsServiceTest` |
| Plain-text passwords, open admin routes | BCrypt, roles, Spring Security (401 / 403) | `LoginServiceTest`, `SessionAuthFilterTest` |

## Stack
Java 21, Spring Boot 4, Spring Security, MongoDB, Redis, React 19 + Vite, Docker Compose,
JUnit 5 + Mockito, JaCoCo, GitHub Actions.

## Run it
```bash
docker compose up --build
```
- Frontend: http://localhost:3000
- API: http://localhost:8080 · health: http://localhost:8080/actuator/health
- A demo catalog is seeded. An admin account is created from `APP_ADMIN_USERNAME` /
  `APP_ADMIN_PASSWORD` (defaults `admin` / `change-me-now` in `docker-compose.yml`; **change them** before
  deploying anywhere public, for example with a `.env` file).

Without Docker: start MongoDB and Redis locally, then `./mvnw spring-boot:run`.

## API

| Method | Path | Who | Notes |
|---|---|---|---|
| POST | `/register` | anyone | always creates a `USER` |
| POST | `/login` · `/logout` · GET `/verify` | anyone | HttpOnly cookie, session in Redis (60 min) |
| GET | `/api/products`, `/api/products/{name}`, `/api/products/search` | anyone | Redis cache-aside, 5 min TTL |
| POST | `/api/products` | **ADMIN** | others get 403, anonymous gets 401 |
| POST | `/api/orders` | logged in | optional `Idempotency-Key` header. 201 created, 200 + `Idempotent-Replay: true` for a retry, 409 sold out or same key in flight |
| GET | `/api/orders`, `/api/orders/{id}` | owner or admin | |
| POST | `/api/orders/{id}/cancel` | owner or admin | only `CONFIRMED` orders; stock is returned once |

Order body: `{"items":[{"productId":"...","quantity":2}]}`. Errors share one shape:
`{timestamp, status, error, message}`.

Try the retry safety:
```bash
curl -i -b cookies -H "Content-Type: application/json" -H "Idempotency-Key: demo-1" \
  -d '{"items":[{"productId":"<id>","quantity":1}]}' http://localhost:8080/api/orders
# run it again: 200 with the same order id and Idempotent-Replay: true, stock deducted once
```
To see the payment-failure path, set `app.payment.failure-rate=0.5`.

## Tests
```bash
./mvnw verify            # unit tests + JaCoCo report in target/site/jacoco/index.html
```
`OrderConcurrencyTest` needs a MongoDB (`docker run -d -p 27017:27017 mongo:7`); without one it is
skipped, not failed. CI runs it against a Mongo service container.

Load test for the cached search: `k6 run perf/search.js` (see the comments in the file for the
conditions to quote with any number).

## Design decisions
- **Atomic update instead of transactions for stock.** A single-document update is atomic in MongoDB, so
  the stock check and the decrement cannot be separated, and no replica set is required. If an order ever
  needs several documents to change together, move to multi-document transactions.
- **Idempotency key per user, in Redis.** `SET NX` makes "first request wins" atomic. A short in-flight lock
  (60 s) means a crashed request cannot block a key for long; finished keys are kept for 24 h.
  A second request while the first is still running gets 409 rather than waiting.
- **Cache invalidation by version number.** Every cache key contains a version; saving a product increments it,
  so all old keys become unreachable instantly without scanning Redis. Cached stock can be up to 5 minutes
  stale, which is fine because checkout never reads the cache.
- **Session cookie + Redis kept, wrapped in Spring Security.** A filter turns the session into a
  `ROLE_USER` / `ROLE_ADMIN` authentication. Sessions can be revoked instantly, unlike a stateless JWT.

## Limitations and next steps
- No multi-document transaction: a crash between reserving stock and saving the order can leave stock reserved.
  A reservation record with expiry, or an outbox, would fix it.
- Payment is a mock with a configurable failure rate.
- Prices are `double`; use `BigDecimal` / `Decimal128` for real money.
- No rate limiting, Kafka events or integration tests with Testcontainers yet.
- The React UI does not have cart or order screens yet.
- Existing plain-text passwords are upgraded to BCrypt the next time that user logs in.

## Project layout
```
src/main/java/com/example/e_commerse/
  config/        SecurityConfig, AdminSeeder, DemoDataSeeder
  security/      SessionAuthFilter (cookie -> role)
  controller/    LoginController, ProductController
  service/       LoginService, ProductsService (cache-aside)
  order/         CustomerOrder, OrderService, OrderController, StockService
  idempotency/   IdempotencyService
  payment/       MockPaymentService
  exception/     ApiException, GlobalExceptionHandler
perf/search.js   k6 load test
.github/workflows/ci.yml
```
