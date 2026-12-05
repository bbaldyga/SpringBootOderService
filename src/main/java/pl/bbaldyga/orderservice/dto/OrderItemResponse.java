package pl.bbaldyga.orderservice.dto;

import pl.bbaldyga.orderservice.entity.OrderItem;

import java.math.BigDecimal;

public record OrderItemResponse(Long id, String productName, Integer quantity, BigDecimal unitPrice) {
    public static OrderItemResponse from(OrderItem item) {
        return new OrderItemResponse(item.getId(), item.getProductName(), item.getQuantity(), item.getUnitPrice());
    }
}