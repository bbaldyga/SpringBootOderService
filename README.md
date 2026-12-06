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
so the transaction works as intended: when something fails (e.g. insufficient stock),
the order and the stock changes are rolled back together.


## Security

The service is an OAuth2 **resource server**: it does not issue tokens, it only validates
JWTs issued by Keycloak and authorizes requests based on the roles inside the token.

### Running Keycloak and getting a token

Keycloak starts together with Postgres (`docker compose up -d`) and imports the `orders`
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
  keeps `/actuator/health` public and requires authentication for everything else.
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
| `/actuator/health` | public |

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

### Known simplifications

- Authorization is role-based only: any `USER` can read and modify any customer or order
  (no ownership checks).
- 401/403 responses use Spring Security's defaults, not `ProblemDetail`.

### Spring vs Quarkus

In Quarkus the same setup is done with the OIDC extension configured in `application.properties`
(including the path of the role claim) and `@RolesAllowed` on endpoints. In Spring Security the
filter chain is configured in code (`SecurityFilterChain`), and role mapping is a custom converter.