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