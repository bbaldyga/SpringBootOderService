package pl.bbaldyga.orderservice.repository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import pl.bbaldyga.orderservice.TestcontainersConfiguration;
import pl.bbaldyga.orderservice.entity.Customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs against a real PostgreSQL (Testcontainers) with Flyway migrations applied,
 * instead of the embedded database @DataJpaTest would use by default.
 * Each test runs in a transaction that is rolled back afterwards.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
class CustomerRepositoryTest {

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    EntityManager em;

    @Test
    void save_assignsIdAndCreatedAt() {
        Customer saved = customerRepository.save(new Customer("jan@example.com", "Jan"));
        em.flush();
        em.clear();

        Customer loaded = customerRepository.findById(saved.getId()).orElseThrow();

        assertThat(loaded.getId()).isNotNull();
        assertThat(loaded.getEmail()).isEqualTo("jan@example.com");
        assertThat(loaded.getName()).isEqualTo("Jan");
        assertThat(loaded.getCreatedAt()).isNotNull();
    }

    @Test
    void existsByEmail_returnsTrueOnlyForExistingEmail() {
        customerRepository.save(new Customer("jan@example.com", "Jan"));

        assertThat(customerRepository.existsByEmail("jan@example.com")).isTrue();
        assertThat(customerRepository.existsByEmail("nobody@example.com")).isFalse();
    }

    @Test
    void findByEmail_returnsCustomerOrEmpty() {
        Customer saved = customerRepository.save(new Customer("jan@example.com", "Jan"));

        assertThat(customerRepository.findByEmail("jan@example.com")).contains(saved);
        assertThat(customerRepository.findByEmail("nobody@example.com")).isEmpty();
    }

    @Test
    void existsByEmailAndIdNot_ignoresOwnRecord() {
        Customer jan = customerRepository.save(new Customer("jan@example.com", "Jan"));
        Customer anna = customerRepository.save(new Customer("anna@example.com", "Anna"));

        // own email is not a conflict
        assertThat(customerRepository.existsByEmailAndIdNot("jan@example.com", jan.getId())).isFalse();
        // somebody else's email is a conflict
        assertThat(customerRepository.existsByEmailAndIdNot("anna@example.com", jan.getId())).isTrue();
        assertThat(customerRepository.existsByEmailAndIdNot("jan@example.com", anna.getId())).isTrue();
    }

    @Test
    void save_duplicateEmail_violatesUniqueConstraint() {
        customerRepository.saveAndFlush(new Customer("jan@example.com", "Jan"));

        assertThatThrownBy(() -> customerRepository.saveAndFlush(new Customer("jan@example.com", "Another Jan")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
