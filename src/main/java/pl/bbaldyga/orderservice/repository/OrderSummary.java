package pl.bbaldyga.orderservice.repository;

import pl.bbaldyga.orderservice.enums.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record OrderSummary(Long id, Instant createdAt, OrderStatus status, BigDecimal total) {};