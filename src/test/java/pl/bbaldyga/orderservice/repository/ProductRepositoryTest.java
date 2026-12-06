package pl.bbaldyga.orderservice.repository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import pl.bbaldyga.orderservice.TestcontainersConfiguration;
import pl.bbaldyga.orderservice.entity.Product;
import pl.bbaldyga.orderservice.exception.InsufficientStockException;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Note: Flyway V2 seeds a few products (Laptop, Mysz, ...), and the seed data stays in the database.
 * These tests use their own product names to stay independent of it.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
class ProductRepositoryTest {

    @Autowired
    ProductRepository productRepository;

    @Autowired
    EntityManager em;

    private Product persist(String name, int stock) {
        return productRepository.save(new Product(name, stock, new BigDecimal("10.00")));
    }

    @Test
    void findByProductNameIn_returnsOnlyMatchingProducts() {
        persist("Test-A", 5);
        persist("Test-B", 5);
        persist("Test-C", 5);
        em.flush();
        em.clear();

        List<Product> found = productRepository.findByProductNameIn(List.of("Test-A", "Test-C", "Test-missing"));

        assertThat(found).extracting(Product::getProductName).containsExactlyInAnyOrder("Test-A", "Test-C");
    }

    @Test
    void findByProductName_returnsProductOrEmpty() {
        persist("Test-A", 5);

        assertThat(productRepository.findByProductName("Test-A")).isPresent();
        assertThat(productRepository.findByProductName("Test-missing")).isEmpty();
    }

    @Test
    void save_duplicateProductName_violatesUniqueConstraint() {
        productRepository.saveAndFlush(new Product("Test-A", 1, new BigDecimal("1.00")));

        assertThatThrownBy(() -> productRepository.saveAndFlush(new Product("Test-A", 2, new BigDecimal("2.00"))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void decreaseStock_isPersistedByDirtyCheckingAndBumpsVersion() {
        Product saved = persist("Test-A", 10);
        em.flush();
        em.clear();

        Product loaded = productRepository.findById(saved.getId()).orElseThrow();
        Long versionBefore = loaded.getVersion();
        loaded.decreaseStock(3); // no save(): the managed entity is flushed by dirty checking
        em.flush();
        em.clear();

        Product reloaded = productRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getStockQuantity()).isEqualTo(7);
        assertThat(reloaded.getVersion()).isGreaterThan(versionBefore);
    }

    @Test
    void decreaseStock_moreThanAvailable_throwsAndKeepsStock() {
        Product product = persist("Test-A", 2);

        assertThatThrownBy(() -> product.decreaseStock(3)).isInstanceOf(InsufficientStockException.class);
        assertThat(product.getStockQuantity()).isEqualTo(2);
    }

    @Test
    void decreaseStock_wholeStock_isAllowedAndDatabaseAcceptsZero() {
        Product saved = persist("Test-A", 2);
        em.flush();
        em.clear();

        Product loaded = productRepository.findById(saved.getId()).orElseThrow();
        loaded.decreaseStock(2);
        em.flush(); // CHECK (stock_quantity >= 0) must accept 0
        em.clear();

        assertThat(productRepository.findById(saved.getId()).orElseThrow().getStockQuantity()).isZero();
    }

    @Test
    void save_staleVersion_failsWithOptimisticLockingException() {
        Product saved = persist("Test-A", 10);
        em.flush();
        em.clear();

        Product staleCopy = productRepository.findById(saved.getId()).orElseThrow();
        em.detach(staleCopy);

        Product current = productRepository.findById(saved.getId()).orElseThrow();
        current.decreaseStock(1);
        em.flush(); // version in the database moves on

        staleCopy.decreaseStock(1);

        assertThatThrownBy(() -> productRepository.saveAndFlush(staleCopy))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }
}
