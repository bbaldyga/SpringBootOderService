package pl.bbaldyga.orderservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

public record OrderItemRecord(@NotBlank String productName, @NotNull @Positive Integer quantity, @NotNull @PositiveOrZero BigDecimal unitPrice) {
}
