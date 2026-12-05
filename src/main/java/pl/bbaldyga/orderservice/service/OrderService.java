package pl.bbaldyga.orderservice.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bbaldyga.orderservice.dto.CreateOrderRequest;
import pl.bbaldyga.orderservice.dto.OrderItemRecord;
import pl.bbaldyga.orderservice.dto.OrderResponse;
import pl.bbaldyga.orderservice.entity.Customer;
import pl.bbaldyga.orderservice.entity.Order;
import pl.bbaldyga.orderservice.exception.NotFoundException;
import pl.bbaldyga.orderservice.repository.CustomerRepository;
import pl.bbaldyga.orderservice.repository.OrderRepository;
import pl.bbaldyga.orderservice.repository.OrderSummary;

import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final CustomerRepository customerRepository;

    @Transactional
    public OrderResponse create(CreateOrderRequest request) {
        Customer customer = customerRepository.findById(request.customerId()).orElseThrow(() -> new NotFoundException("Customer " + request.customerId() + " not found"));


        BigDecimal total = request.orderItems().stream()
                .map(i -> i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);


        Order newOrder = new Order(customer, total);
        for (OrderItemRecord item : request.orderItems()) {
            newOrder.addItem(item.productName(), item.quantity(), item.unitPrice());
        }

        orderRepository.save(newOrder);
        return OrderResponse.from(newOrder);
    }

    @Transactional(readOnly = true)
    public OrderResponse getById(Long id) {
        Order order = orderRepository.findWithItemsById(id)
                .orElseThrow(() -> new NotFoundException("Order " + id + " not found"));
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public List<OrderSummary> getSummariesByCustomer(Long customerId) {
        if (!customerRepository.existsById(customerId)) {
            throw new NotFoundException("Customer " + customerId + " not found");
        }
        return orderRepository.findSummariesByCustomerId(customerId);
    }
}