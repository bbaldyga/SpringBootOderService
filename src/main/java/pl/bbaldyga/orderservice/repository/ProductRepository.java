package pl.bbaldyga.orderservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import pl.bbaldyga.orderservice.entity.Product;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product,Long> {
    Optional<Product> findByProductName(String productName);
    List<Product> findByProductNameIn(Collection<String> productNames);
}
