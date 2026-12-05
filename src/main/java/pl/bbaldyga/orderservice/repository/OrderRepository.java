package pl.bbaldyga.orderservice.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import pl.bbaldyga.orderservice.entity.Order;

import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order,Long> {
    List<Order> findByCustomerId(Long customerId);
    @Query("select new pl.bbaldyga.orderservice.repository.OrderSummary(o.id, o.createdAt, o.status, o.total) " +
            "from Order o where o.customer.id = :customerId")
    List<OrderSummary> findSummariesByCustomerId(Long customerId);
    @EntityGraph(attributePaths = "items")
    Optional<Order> findWithItemsById(Long id);
}
