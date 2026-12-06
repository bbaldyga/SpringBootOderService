![CI](https://github.com/bbaldyga/SpringBootOderService/actions/workflows/ci.yml/badge.svg)

# Order Service

REST API for customers and orders. Java 21, Spring Boot 4, PostgreSQL (Flyway), OAuth2/JWT with Keycloak, Docker. Built as a portfolio project by a Quarkus developer, with notes on where Spring differs (see [Spring vs Quarkus](#spring-vs-quarkus)).

## Architecture

- **Controller -> Service -> Repository.** Controllers handle HTTP and validation only, services own the transactions, repositories are Spring Data interfaces (derived queries and one `@Query` projection).
- **DTOs are records**, entities never leave the service layer (mapping happens inside the transaction, `open-in-view` is off).
- **Errors** are returned as RFC 9457 `ProblemDetail` by one `@RestControllerAdvice`.
- **Security:** stateless resource server validating Keycloak JWTs, roles checked with `@PreAuthorize`.
- **Order flow:** an order is created as `NEW`, stock is decreased, the payment service is called, and on success the order becomes `PAID`, all in one transaction. Any failure rolls everything back.

## API

| Method | Path | Role | Success | Typical errors |
|---|---|---|---|---|
| POST | `/customers` | USER, ADMIN | 201 | 400, 409 (email taken) |
| GET | `/customers/{id}` | USER, ADMIN | 200 | 404 |
| GET | `/customers` | ADMIN | 200 | |
| PUT | `/customers/{id}` | USER, ADMIN | 200 | 400, 404, 409 |
| DELETE | `/customers/{id}` | ADMIN | 204 | 404 |
| POST | `/orders` | USER, ADMIN | 201 | 400, 404 (customer or product), 409 (stock, concurrent update), 402 (payment rejected), 503 (payment unavailable) |
| GET | `/orders/{id}` | USER, ADMIN | 200 | 404 |
| GET | `/customers/{id}/orders` | USER, ADMIN | 200 (paged) | 400 (sort field), 404 |

All endpoints return 401 without a valid token. The orders list supports `page`, `size` and `sort` (only `id`, `createdAt`, `status` and `total` are allowed as sort fields).

## Running locally

Requirements: Docker (with Compose). Nothing else is needed to run the app.

```bash
docker compose up --build -d
```

This starts:

| Service | Port | Purpose |
|---|---|---|
| `app` | 8080 | the Order Service |
| `postgres` | 5432 | database (Flyway applies the migrations on startup) |
| `keycloak` | 8081 | identity provider with the `orders` realm imported |
| `payments-stub` | 1080 | MockServer playing the external payment service |

Check that it works:

```bash
curl http://localhost:8080/actuator/health
```

Stop everything with `docker compose down` (add `-v` to also remove the database volume).

### Configuration

All settings come from environment variables, so no secrets are baked into the image. The defaults in `application.yaml` are for local development.

| Variable | Default | Meaning |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/orders` | JDBC URL |
| `DB_USERNAME` / `DB_PASSWORD` | `orders` / `orders` | database credentials (development values) |
| `JWT_ISSUER_URI` | `http://localhost:8081/realms/orders` | expected `iss` claim of the tokens |
| `PAYMENTS_BASE_URL` | `http://localhost:1080` | payment service |

The credentials in `compose.yaml` and in the Keycloak realm file are throwaway development values for local use only. A real deployment would inject them from a secret store.

### Two Keycloak addresses in Docker

Tokens are requested from the host, so their `iss` claim is `http://localhost:8081/realms/orders`. Inside the Docker network that address does not reach Keycloak, so the app container cannot use it for discovery. The `app` service therefore sets two things separately:

- `JWT_ISSUER_URI` (`localhost:8081`): only compared with the `iss` claim of incoming tokens.
- `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWKSETURI` (`http://keycloak:8080/...`): where the app downloads the signing keys from, using the Docker service name.

## Security

The service is an OAuth2 **resource server**: it does not issue tokens, it only validates
JWTs issued by Keycloak and authorizes requests based on the roles inside the token.

### Getting a token

Keycloak starts together with the rest of the stack (`docker compose up -d`) and imports the `orders`
realm from `keycloak/realm-orders.json` (dev-only users `user`/`user` with role `USER`
and `admin`/`admin` with roles `ADMIN` and `USER`).

```bash
curl -s -X POST http://localhost:8081/realms/orders/protocol/openid-connect/token \
  -d grant_type=password -d client_id=order-service-client \
  -d username=user -d password=user
```

Use the returned `access_token` as `Authorization: Bearer <token>`. Tokens expire after
5 minutes.

### How requests are secured

- A `SecurityFilterChain` bean configures the app as stateless (no HTTP session),
  keeps `/actuator/health` and `/actuator/prometheus` public and requires authentication for everything else.
- The JWT is validated against the issuer configured in `spring.security.oauth2.resourceserver.jwt.issuer-uri`:
  signature (keys fetched from the issuer), expiration and issuer claim. The audience is not checked.
- Keycloak puts roles in the `realm_access.roles` claim, which Spring does not read by default.
  A custom `JwtAuthenticationConverter` maps each role to an authority with the `ROLE_` prefix,
  so `hasRole('ADMIN')` works.
- Authorization is done at method level with `@PreAuthorize` (`@EnableMethodSecurity`).

| Endpoint | Required role |
|---|---|
| `GET /customers`, `DELETE /customers/{id}` | `ADMIN` |
| All other customer and order endpoints | `USER` or `ADMIN` |
| `/actuator/health`, `/actuator/prometheus` | public |

### 401 vs 403

- **401 Unauthorized**: the request is not authenticated (missing, invalid or expired token).
  Produced by the bearer-token filter; the reason is in the `WWW-Authenticate` header.
- **403 Forbidden**: the token is valid, but the user lacks the required role.
  Produced by method security (`AccessDeniedException`).

### Why CSRF is disabled

CSRF attacks rely on the browser attaching credentials automatically (cookies, session).
This API is stateless and expects the token in the `Authorization` header, which a browser
does not add on its own, so CSRF protection adds nothing here.

### Verified manually (Bruno)

| Request | Token | Result |
|---|---|---|
| `GET /customers` | none | 401 |
| `GET /actuator/health` | none | 200 |
| `GET /customers` | `user` | 403 |
| `GET /customers` | `admin` | 200 |
| `DELETE /customers/{id}` | `user` | 403 |
| `DELETE /customers/{id}` | `admin` | 204 |
| `POST /orders` | `user` | 201 |

The same rules are covered by automated tests (see [Testing](#testing)).

### Known simplifications

- Authorization is role-based only: any `USER` can read and modify any customer or order
  (no ownership checks).
- 401/403 responses use Spring Security's defaults, not `ProblemDetail`.

## Transactions and the self-invocation pitfall

`@Transactional` works through a proxy. Spring wraps the bean (e.g. `OrderService`)
in a proxy that opens a transaction before the method call and commits (or rolls back)
afterwards. The proxy only sits "outside" the bean.

If a method calls another method of the same class via `this`, the call bypasses
the proxy and the annotation on the called method has no effect:

```java
@Service
class OrderService {
    public void placeBatch(List<CreateOrderRequest> requests) {   // no @Transactional
        for (var r : requests) {
            create(r);        // call through `this` -> no transaction
        }
    }

    @Transactional
    public OrderResponse create(CreateOrderRequest request) { ... }
}
```

Here `create` would run without a transaction: stock changes would not be persisted
and a failure midway would not roll back earlier work.

The fix is to move the transactional method into a separate bean and call it through
the injected field (so the call goes through the proxy). Alternatives: self-injection
or `TransactionTemplate`.

In this project `OrderController` calls `OrderService.create` from the outside,
so the transaction works as intended: when something fails (e.g. insufficient stock or a rejected payment),
the order and the stock changes are rolled back together.

## Design notes

### Payment call inside the database transaction

`OrderService.create` calls the payment service while the DB transaction is still open. If the payment is rejected or fails, the exception rolls back the order and the stock changes together, which keeps the data consistent and is covered by the integration test.

The trade-off is that a slow payment service keeps a DB connection and row locks open. Also, if the payment succeeds but the commit fails afterwards, the customer has been charged for an order that does not exist. A production system would avoid this by saving the order as `PENDING`, committing, and then charging (outbox pattern or a saga with a compensating refund). This project keeps the simple version on purpose.

### Concurrent orders and optimistic locking

`Product` has a `@Version` field. When two transactions change the same product at the same time, the second one fails with `ObjectOptimisticLockingFailureException`, which the API maps to HTTP 409. The client is expected to retry. The load test below shows this under contention.

## Testing

Run everything with `./mvnw verify`. Docker must be running, because the tests start PostgreSQL via Testcontainers.

| Layer | Annotation | What it covers |
|---|---|---|
| Controllers | `@WebMvcTest` + MockMvc | HTTP contract of every endpoint: status codes, JSON bodies, validation errors, ProblemDetail, 401 without a token, 403 for the wrong role. Services are replaced with `@MockitoBean`; tokens come from the `jwt()` post-processor. |
| Repositories | `@DataJpaTest` + Testcontainers | Derived queries, the `@Query` projection with paging and sorting, `@EntityGraph`, lazy loading, unique constraints, optimistic locking. Runs on real PostgreSQL with the Flyway migrations, not on H2. |
| Service logic | Mockito (no Spring) | Order creation rules in isolation: unknown customer or product, insufficient stock, payment failures. |
| Payment client | MockServer (in-process) | Real HTTP calls: approved, declined (402), declined in body, 5xx, service not reachable. |
| End to end | `@SpringBootTest` + Testcontainers + MockServer | The whole order flow with real transactions. Verifies rollback: insufficient stock on the second item, payment rejected after the order was already inserted, payment service down. |

PostgreSQL is wired in with `@ServiceConnection` on a `@TestConfiguration` bean, so no connection properties are needed. The payment service URL is injected with `@DynamicPropertySource`. Seed products from the migration stay in the test database, so tests create their own data with unique names.

## Observability

Spring Boot Actuator with Micrometer exposes metrics in Prometheus format.

| Endpoint | Access | Purpose |
|---|---|---|
| `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` | public | health and probes |
| `/actuator/prometheus` | public | metrics for Prometheus |
| `/actuator/info` | requires a token | |

Metrics include JVM, HikariCP connection pool, and per-endpoint request counters and latencies (`http_server_requests_seconds_*`, tagged with URI and status).

The Prometheus endpoint is public so a scraper can read it without a JWT. **In production it should not be reachable from the internet**: either restrict it at the network level or move the management endpoints to a separate port (`management.server.port`).

Handy example: how many orders ended with which status.

```bash
curl -s http://localhost:8080/actuator/prometheus | grep 'uri="/orders"'
```

## Load test (k6)

The script `k6/load-test.js` ramps up to 10 virtual users for about 90 seconds. Each user randomly reads a customer (60%), lists the customer's orders with paging and sorting (20%), or places an order (20%), which goes through the database transaction and the payment stub.

Credentials are passed as variables, nothing is stored in the repo.

```bash
# one-time preparation: enough stock for the product used by the test
docker compose exec postgres psql -U orders -d orders \
  -c "UPDATE product SET stock_quantity = 1000000 WHERE product_name = 'Mysz';"

k6 run -e CLIENT_ID=order-service-client -e KC_USER=admin -e KC_PASSWORD=admin k6/load-test.js
```

Thresholds: error rate below 1%, p95 below 500 ms, order conflicts below 10%.

### Result

Run locally with everything in Docker on one machine (12 logical processors), 10 virtual users, 200 ms pause between requests:

| Metric | Value |
|---|---|
| Requests | 3698 (about 41 req/s) |
| Failed requests | 0.00% |
| Latency p95 | 9.21 ms |
| Latency average | 4.15 ms |
| Order conflicts (HTTP 409) | 5.97% (44 of 736 orders) |

The throughput reflects the pause in the script (10 users x 5 iterations per second), not the capacity of the service, so the useful numbers are latency and error rate at this load.

### Order conflicts (409)

All virtual users order the same product, and `Product` uses optimistic locking (`@Version`). When two transactions modify the same row at the same time, the second one fails with `ObjectOptimisticLockingFailureException`, which the API maps to HTTP 409 and the client is expected to retry. This is intended behavior and the k6 script counts it separately from real errors.

The alternative is a pessimistic lock on the product rows, which removes the conflicts but serializes orders for the same product and lowers throughput (products would have to be locked in a fixed order to avoid deadlocks).

## Continuous integration

GitHub Actions (`.github/workflows/ci.yml`) runs on every push to `master` and on every pull request:

1. builds the project and runs all tests with `./mvnw verify` (Java 21, Testcontainers on the runner's Docker),
2. builds the Docker image.

The tests need no secrets: PostgreSQL is started by Testcontainers, tokens are simulated with the Spring Security test support and the payment service is a MockServer.

## Spring vs Quarkus

Notes from a developer with several years of Quarkus experience.

| Topic | Quarkus | Spring Boot (this project) |
|---|---|---|
| Dependency injection | CDI, `@Inject` (often on fields) | Constructor injection (`@RequiredArgsConstructor`), no field injection |
| Persistence | Panache (active record or repository) | Spring Data: you declare an interface, the implementation is generated; derived queries from method names |
| Table and column naming | Hibernate defaults | Spring Boot applies a snake_case naming strategy (`createdAt` -> `created_at`) |
| Transactions | `@Transactional` via interceptors generated at build time (ArC) | `@Transactional` via runtime proxies, so a call through `this` bypasses it (see [Transactions](#transactions-and-the-self-invocation-pitfall)) |
| Error mapping | `ExceptionMapper` | `@RestControllerAdvice` with `@ExceptionHandler`, returning `ProblemDetail` |
| Security | OIDC extension configured in `application.properties` (incl. role claim path), `@RolesAllowed` | `SecurityFilterChain` configured in code, custom `JwtAuthenticationConverter` for roles, `@PreAuthorize` |
| Metrics | `quarkus-micrometer` extension | Actuator and Micrometer are part of the default stack |
| Test containers | Dev Services start containers automatically | Explicit `@ServiceConnection` bean: more code, nothing implicit |
| Test scope | `@QuarkusTest` boots the full app | Test slices (`@WebMvcTest`, `@DataJpaTest`) load only a part of the context, so they start faster |
| Mocking in tests | `@InjectMock` | `@MockitoBean` |
