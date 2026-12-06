package pl.bbaldyga.orderservice.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import pl.bbaldyga.orderservice.dto.CreateOrderRequest;
import pl.bbaldyga.orderservice.dto.OrderItemRecord;
import pl.bbaldyga.orderservice.dto.OrderResponse;
import pl.bbaldyga.orderservice.entity.Customer;
import pl.bbaldyga.orderservice.entity.Order;
import pl.bbaldyga.orderservice.entity.Product;
import pl.bbaldyga.orderservice.enums.OrderStatus;
import pl.bbaldyga.orderservice.exception.InsufficientStockException;
import pl.bbaldyga.orderservice.exception.InvalidSortException;
import pl.bbaldyga.orderservice.exception.NotFoundException;
import pl.bbaldyga.orderservice.exception.PaymentFailedException;
import pl.bbaldyga.orderservice.payment.PaymentClient;
import pl.bbaldyga.orderservice.repository.CustomerRepository;
import pl.bbaldyga.orderservice.repository.OrderRepository;
import pl.bbaldyga.orderservice.repository.OrderSummary;
import pl.bbaldyga.orderservice.repository.ProductRepository;
import pl.bbaldyga.orderservice.support.TestData;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Plain unit test: no Spring context, no database. Repositories and the payment client are mocks.
 * Transaction rollback is not testable here (there is no transaction), see OrderFlowIntegrationTest.
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    OrderRepository orderRepository;

    @Mock
    CustomerRepository customerRepository;

    @Mock
    ProductRepository productRepository;

    @Mock
    PaymentClient paymentClient;

    @InjectMocks
    OrderService orderService;

    private static CreateOrderRequest request(Long customerId, OrderItemRecord... items) {
        return new CreateOrderRequest(customerId, List.of(items));
    }

    private static OrderItemRecord item(String name, int quantity, String unitPrice) {
        return new OrderItemRecord(name, quantity, new BigDecimal(unitPrice));
    }

    // ---- create ----

    @Test
    void create_happyPath_decreasesStockSavesOrderAndChargesTotal() {
        Customer customer = new Customer("jan@example.com", "Jan");
        Product laptop = new Product("Laptop", 10, new BigDecimal("3499.99"));
        Product mouse = new Product("Mysz", 50, new BigDecimal("89.50"));
        given(customerRepository.findById(1L)).willReturn(Optional.of(customer));
        given(productRepository.findByProductNameIn(anyCollection())).willReturn(List.of(laptop, mouse));
        given(orderRepository.save(any(Order.class))).willAnswer(invocation -> invocation.getArgument(0));

        OrderResponse response = orderService.create(request(1L,
                item("Laptop", 1, "3499.99"),
                item("Mysz", 2, "89.50")));

        assertThat(response.status()).isEqualTo(OrderStatus.PAID);
        assertThat(response.total()).isEqualByComparingTo("3678.99");
        assertThat(response.items()).hasSize(2);
        assertThat(response.items().get(0).productName()).isEqualTo("Laptop");
        assertThat(response.items().get(1).quantity()).isEqualTo(2);

        assertThat(laptop.getStockQuantity()).isEqualTo(9);
        assertThat(mouse.getStockQuantity()).isEqualTo(48);

        ArgumentCaptor<Order> saved = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(saved.capture());
        assertThat(saved.getValue().getCustomer()).isSameAs(customer);
        assertThat(saved.getValue().getItems()).hasSize(2);

        verify(paymentClient).charge(any(), argThat(amount -> amount.compareTo(new BigDecimal("3678.99")) == 0));
    }

    @Test
    void create_unknownCustomer_throwsNotFoundAndTouchesNothingElse() {
        given(customerRepository.findById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.create(request(99L, item("Laptop", 1, "10.00"))))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("99");

        verifyNoInteractions(productRepository, orderRepository, paymentClient);
    }

    @Test
    void create_unknownProduct_throwsNotFoundAndDoesNotSaveOrCharge() {
        given(customerRepository.findById(1L)).willReturn(Optional.of(new Customer("jan@example.com", "Jan")));
        given(productRepository.findByProductNameIn(anyCollection())).willReturn(List.of());

        assertThatThrownBy(() -> orderService.create(request(1L, item("Ghost", 1, "10.00"))))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Ghost");

        verify(orderRepository, never()).save(any());
        verifyNoInteractions(paymentClient);
    }

    @Test
    void create_insufficientStock_throwsAndDoesNotSaveOrCharge() {
        Product laptop = new Product("Laptop", 1, new BigDecimal("10.00"));
        given(customerRepository.findById(1L)).willReturn(Optional.of(new Customer("jan@example.com", "Jan")));
        given(productRepository.findByProductNameIn(anyCollection())).willReturn(List.of(laptop));

        assertThatThrownBy(() -> orderService.create(request(1L, item("Laptop", 5, "10.00"))))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("Laptop");

        assertThat(laptop.getStockQuantity()).isEqualTo(1);
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(paymentClient);
    }

    @Test
    void create_paymentRejected_propagatesExceptionSoTransactionRollsBack() {
        Product laptop = new Product("Laptop", 10, new BigDecimal("10.00"));
        given(customerRepository.findById(1L)).willReturn(Optional.of(new Customer("jan@example.com", "Jan")));
        given(productRepository.findByProductNameIn(anyCollection())).willReturn(List.of(laptop));
        given(orderRepository.save(any(Order.class))).willAnswer(invocation -> invocation.getArgument(0));
        willThrow(new PaymentFailedException("rejected")).given(paymentClient).charge(any(), any());

        assertThatThrownBy(() -> orderService.create(request(1L, item("Laptop", 1, "10.00"))))
                .isInstanceOf(PaymentFailedException.class);

        // The exception leaves the @Transactional method, which is what makes Spring roll back.
        verify(orderRepository).save(any(Order.class));
    }

    // ---- getById ----

    @Test
    void getById_returnsOrderWithItems() {
        Order order = new Order(new Customer("jan@example.com", "Jan"), new BigDecimal("20.00"));
        order.addItem("Laptop", 2, new BigDecimal("10.00"));
        given(orderRepository.findWithItemsById(5L)).willReturn(Optional.of(order));

        OrderResponse response = orderService.getById(5L);

        assertThat(response.total()).isEqualByComparingTo("20.00");
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).productName()).isEqualTo("Laptop");
    }

    @Test
    void getById_unknownOrder_throwsNotFound() {
        given(orderRepository.findWithItemsById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getById(99L))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("99");
    }

    // ---- getSummariesByCustomer ----

    @Test
    void getSummariesByCustomer_returnsPageFromRepository() {
        Pageable pageable = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "total"));
        Page<OrderSummary> page = new PageImpl<>(List.of(TestData.orderSummary()), pageable, 1);
        given(customerRepository.existsById(1L)).willReturn(true);
        given(orderRepository.findSummariesByCustomerId(eq(1L), eq(pageable))).willReturn(page);

        Page<OrderSummary> result = orderService.getSummariesByCustomer(1L, pageable);

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getTotalElements()).isEqualTo(1);
    }

    @Test
    void getSummariesByCustomer_unknownCustomer_throwsNotFound() {
        given(customerRepository.existsById(99L)).willReturn(false);

        assertThatThrownBy(() -> orderService.getSummariesByCustomer(99L, PageRequest.of(0, 10)))
                .isInstanceOf(NotFoundException.class);

        verifyNoInteractions(orderRepository);
    }

    @Test
    void getSummariesByCustomer_forbiddenSortField_throwsInvalidSort() {
        // lenient: depending on where the sort check sits, existsById may or may not be reached
        lenient().when(customerRepository.existsById(1L)).thenReturn(true);

        assertThatThrownBy(() -> orderService.getSummariesByCustomer(
                1L, PageRequest.of(0, 10, Sort.by("password"))))
                .isInstanceOf(InvalidSortException.class)
                .hasMessageContaining("password");

        verifyNoInteractions(orderRepository);
    }
}
