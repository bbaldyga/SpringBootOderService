package pl.bbaldyga.orderservice.dto;

import pl.bbaldyga.orderservice.entity.Customer;

import java.time.Instant;

public record CustomerResponse(Long id, String email, String name, Instant createdAt) {

    public static CustomerResponse from(Customer customer) {
        return new CustomerResponse(
                customer.getId(), customer.getEmail(), customer.getName(), customer.getCreatedAt());
    }
}