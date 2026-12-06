package pl.bbaldyga.orderservice.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bbaldyga.orderservice.dto.CreateOrderRequest;
import pl.bbaldyga.orderservice.dto.OrderItemRecord;
import pl.bbaldyga.orderservice.dto.OrderResponse;
import pl.bbaldyga.orderservice.entity.Customer;
import pl.bbaldyga.orderservice.entity.Order;
import pl.bbaldyga.orderservice.entity.Product;
import pl.bbaldyga.orderservice.exception.InvalidSortException;
import pl.bbaldyga.orderservice.exception.NotFoundException;
import pl.bbaldyga.orderservice.payment.PaymentClient;
import pl.bbaldyga.orderservice.repository.CustomerRepository;
import pl.bbaldyga.orderservice.repository.OrderRepository;
import pl.bbaldyga.orderservice.repository.OrderSummary;
import pl.bbaldyga.orderservice.repository.ProductRepository;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrderService {

    private static final Set<String> ALLOWED_SORT = Set.of("id", "createdAt", "status", "total");

    private final OrderRepository orderRepository;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;
    private final PaymentClient paymentClient;

    @Transactional
    public OrderResponse create(CreateOrderRequest request) {
        Customer customer = customerRepository.findById(request.customerId())
                .orElseThrow(() -> new NotFoundException("Customer " + request.customerId() + " not found"));

        Map<String, Product> products = productRepository
                .findByProductNameIn(request.orderItems().stream().map(OrderItemRecord::productName).toList())
                .stream()
                .collect(Collectors.toMap(Product::getProductName, Function.identity()));

        BigDecimal total = request.orderItems().stream()
                .map(i -> i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Order newOrder = new Order(customer, total);
        for (OrderItemRecord item : request.orderItems()) {
            Product product = products.get(item.productName());
            if (product == null) {
                throw new NotFoundException("Product " + item.productName() + " not found");
            }
            product.decreaseStock(item.quantity());
            newOrder.addItem(item.productName(), item.quantity(), item.unitPrice());
        }

        Order saved = orderRepository.save(newOrder);
        paymentClient.charge(saved.getId(), saved.getTotal());
        saved.markPaid();
        return OrderResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public OrderResponse getById(Long id) {
        Order order = orderRepository.findWithItemsById(id)
                .orElseThrow(() -> new NotFoundException("Order " + id + " not found"));
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public Page<OrderSummary> getSummariesByCustomer(Long customerId, Pageable pageable) {
        pageable.getSort().forEach(order -> {
            if (!ALLOWED_SORT.contains(order.getProperty())) {
                throw new InvalidSortException("Sorting by '" + order.getProperty() + "' is not allowed");
            }
        });

        if (!customerRepository.existsById(customerId)) {
            throw new NotFoundException("Customer " + customerId + " not found");
        }
        return orderRepository.findSummariesByCustomerId(customerId, pageable);
    }
}
