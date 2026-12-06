package pl.bbaldyga.orderservice.repository;

import jakarta.persistence.EntityManager;
import org.hibernate.LazyInitializationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import pl.bbaldyga.orderservice.TestcontainersConfiguration;
import pl.bbaldyga.orderservice.entity.Customer;
import pl.bbaldyga.orderservice.entity.Order;
import pl.bbaldyga.orderservice.enums.OrderStatus;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
class OrderRepositoryTest {

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    EntityManager em;

    private Customer persistCustomer(String email) {
        return customerRepository.save(new Customer(email, "Customer " + email));
    }

    private Order persistOrder(Customer customer, String total, String... productNames) {
        Order order = new Order(customer, new BigDecimal(total));
        for (String productName : productNames) {
            order.addItem(productName, 1, new BigDecimal("10.00"));
        }
        return orderRepository.save(order);
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    @Test
    void save_persistsOrderWithItemsThroughCascade() {
        Customer customer = persistCustomer("jan@example.com");
        Order saved = persistOrder(customer, "30.00", "Laptop", "Mysz");
        flushAndClear();

        Order loaded = orderRepository.findWithItemsById(saved.getId()).orElseThrow();

        assertThat(loaded.getStatus()).isEqualTo(OrderStatus.NEW);
        assertThat(loaded.getTotal()).isEqualByComparingTo("30.00");
        assertThat(loaded.getItems()).hasSize(2);
        assertThat(loaded.getItems()).extracting("productName").containsExactlyInAnyOrder("Laptop", "Mysz");
    }

    @Test
    void findByCustomerId_returnsOnlyOrdersOfThatCustomer() {
        Customer jan = persistCustomer("jan@example.com");
        Customer anna = persistCustomer("anna@example.com");
        persistOrder(jan, "10.00", "A");
        persistOrder(jan, "20.00", "B");
        persistOrder(anna, "30.00", "C");
        flushAndClear();

        List<Order> janOrders = orderRepository.findByCustomerId(jan.getId());
        List<Order> annaOrders = orderRepository.findByCustomerId(anna.getId());

        assertThat(janOrders).hasSize(2);
        assertThat(annaOrders).hasSize(1);
        assertThat(orderRepository.findByCustomerId(-1L)).isEmpty();
    }

    @Test
    void findWithItemsById_loadsItemsEagerly() {
        Customer customer = persistCustomer("jan@example.com");
        Order saved = persistOrder(customer, "20.00", "Laptop", "Mysz");
        flushAndClear();

        Order loaded = orderRepository.findWithItemsById(saved.getId()).orElseThrow();
        em.clear(); // detach: lazy loading is no longer possible, so items must already be there

        assertThat(loaded.getItems()).hasSize(2);
    }

    @Test
    void findById_leavesItemsLazy() {
        Customer customer = persistCustomer("jan@example.com");
        Order saved = persistOrder(customer, "20.00", "Laptop", "Mysz");
        flushAndClear();

        Order loaded = orderRepository.findById(saved.getId()).orElseThrow();
        em.clear(); // detach before the lazy collection is touched

        assertThatThrownBy(() -> loaded.getItems().size())
                .isInstanceOf(LazyInitializationException.class);
    }

    @Test
    void findWithItemsById_unknownId_returnsEmpty() {
        assertThat(orderRepository.findWithItemsById(-1L)).isEmpty();
    }

    @Test
    void findSummariesByCustomerId_returnsProjectionWithPagingAndSorting() {
        Customer jan = persistCustomer("jan@example.com");
        Customer anna = persistCustomer("anna@example.com");
        persistOrder(jan, "10.00", "A");
        persistOrder(jan, "30.00", "B");
        persistOrder(jan, "20.00", "C");
        persistOrder(anna, "999.00", "D");
        flushAndClear();

        Page<OrderSummary> firstPage = orderRepository.findSummariesByCustomerId(
                jan.getId(), PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "total")));
        Page<OrderSummary> secondPage = orderRepository.findSummariesByCustomerId(
                jan.getId(), PageRequest.of(1, 2, Sort.by(Sort.Direction.DESC, "total")));

        assertThat(firstPage.getTotalElements()).isEqualTo(3);
        assertThat(firstPage.getTotalPages()).isEqualTo(2);
        assertThat(firstPage.getContent()).hasSize(2);
        assertThat(firstPage.getContent().get(0).total()).isEqualByComparingTo("30.00");
        assertThat(firstPage.getContent().get(1).total()).isEqualByComparingTo("20.00");
        assertThat(firstPage.getContent().get(0).status()).isEqualTo(OrderStatus.NEW);
        assertThat(firstPage.getContent().get(0).createdAt()).isNotNull();

        assertThat(secondPage.getContent()).hasSize(1);
        assertThat(secondPage.getContent().get(0).total()).isEqualByComparingTo("10.00");
    }

    @Test
    void findSummariesByCustomerId_customerWithoutOrders_returnsEmptyPage() {
        Customer jan = persistCustomer("jan@example.com");
        flushAndClear();

        Page<OrderSummary> page = orderRepository.findSummariesByCustomerId(jan.getId(), PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isZero();
        assertThat(page.getContent()).isEmpty();
    }
}
