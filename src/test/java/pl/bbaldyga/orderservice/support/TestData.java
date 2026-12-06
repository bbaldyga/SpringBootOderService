package pl.bbaldyga.orderservice.support;

import pl.bbaldyga.orderservice.dto.CustomerResponse;
import pl.bbaldyga.orderservice.dto.OrderItemResponse;
import pl.bbaldyga.orderservice.dto.OrderResponse;
import pl.bbaldyga.orderservice.enums.OrderStatus;
import pl.bbaldyga.orderservice.repository.OrderSummary;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Shared fixtures: objects returned by mocked services and JSON bodies sent to the API.
 */
public final class TestData {

    public static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");

    private TestData() {
    }

    // ---- customers ----

    public static CustomerResponse customerResponse() {
        return new CustomerResponse(1L, "jan.kowalski@example.com", "Jan Kowalski", NOW);
    }

    public static String customerJson() {
        return customerJson("jan.kowalski@example.com", "Jan Kowalski");
    }

    public static String customerJson(String email, String name) {
        return """
                {"email": "%s", "name": "%s"}
                """.formatted(email, name);
    }

    // ---- orders ----

    public static OrderResponse orderResponse() {
        return new OrderResponse(
                5L,
                1L,
                OrderStatus.NEW,
                new BigDecimal("3678.99"),
                NOW,
                List.of(
                        new OrderItemResponse(1L, "Laptop", 1, new BigDecimal("3499.99")),
                        new OrderItemResponse(2L, "Mysz", 2, new BigDecimal("89.50"))));
    }

    public static OrderSummary orderSummary() {
        return new OrderSummary(5L, NOW, OrderStatus.NEW, new BigDecimal("3678.99"));
    }

    /** Order with two items, matching {@link #orderResponse()}. */
    public static String orderJson() {
        return """
                {
                  "customerId": 1,
                  "orderItems": [
                    {"productName": "Laptop", "quantity": 1, "unitPrice": 3499.99},
                    {"productName": "Mysz", "quantity": 2, "unitPrice": 89.50}
                  ]
                }
                """;
    }

    /** Order with a single item, used by integration tests against real products. */
    public static String orderJson(long customerId, String productName, int quantity, String unitPrice) {
        return """
                {
                  "customerId": %d,
                  "orderItems": [
                    {"productName": "%s", "quantity": %d, "unitPrice": %s}
                  ]
                }
                """.formatted(customerId, productName, quantity, unitPrice);
    }
}
