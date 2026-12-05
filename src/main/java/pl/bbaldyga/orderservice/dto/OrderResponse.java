package pl.bbaldyga.orderservice.dto;

import pl.bbaldyga.orderservice.entity.Order;
import pl.bbaldyga.orderservice.enums.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderResponse(
        Long id,
        Long customerId,
        OrderStatus status,
        BigDecimal total,
        Instant createdAt,
        List<OrderItemResponse> items
) {
    public static OrderResponse from(Order order) {
        return new OrderResponse(order.getId(), order.getCustomer().getId(), order.getStatus(), order.getTotal(), order.getCreatedAt(), order.getItems().stream().map(OrderItemResponse::from).toList());
    }
}