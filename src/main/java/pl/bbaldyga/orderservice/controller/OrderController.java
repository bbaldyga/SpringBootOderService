package pl.bbaldyga.orderservice.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import pl.bbaldyga.orderservice.dto.CreateOrderRequest;
import pl.bbaldyga.orderservice.dto.OrderResponse;
import pl.bbaldyga.orderservice.repository.OrderSummary;
import pl.bbaldyga.orderservice.service.OrderService;

import java.net.URI;

@RestController
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('USER','ADMIN')")
public class OrderController {

    private final OrderService orderService;

    @PostMapping("/orders")
    public ResponseEntity<OrderResponse> create(@Valid @RequestBody CreateOrderRequest request) {
        OrderResponse response = orderService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(response.id()).toUri();
        return ResponseEntity.created(location).body(response);
    }

    @GetMapping("/orders/{id}")
    public OrderResponse get(@PathVariable Long id) {
        return orderService.getById(id);
    }

    @GetMapping("/customers/{customerId}/orders")
    public Page<OrderSummary> getByCustomer(@PathVariable Long customerId, Pageable pageable) {
        return orderService.getSummariesByCustomer(customerId, pageable);
    }
}