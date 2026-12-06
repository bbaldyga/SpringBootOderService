package pl.bbaldyga.orderservice.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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
    Page<OrderSummary> findSummariesByCustomerId(Long customerId, Pageable pageable);
    @EntityGraph(attributePaths = "items")
    Optional<Order> findWithItemsById(Long id);
}
