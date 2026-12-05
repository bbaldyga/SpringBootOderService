package pl.bbaldyga.orderservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import pl.bbaldyga.orderservice.entity.Customer;

import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer,Long> {
    boolean existsByEmail(String email);
    Optional<Customer> findByEmail(String email);
    boolean existsByEmailAndIdNot(String email, Long id);
}
