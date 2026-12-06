package pl.bbaldyga.orderservice.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.Hibernate;
import pl.bbaldyga.orderservice.exception.InsufficientStockException;

import java.math.BigDecimal;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String productName;

    @Column(nullable = false)
    private Integer stockQuantity;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Version
    private Long version;

    public Product(String productName, Integer stockQuantity, BigDecimal price) {
        this.productName = productName;
        this.stockQuantity = stockQuantity;
        this.price = price;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Product other)) return false;
        return id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return Hibernate.getClass(this).hashCode();
    }

    public void decreaseStock(int quantity) {
        if(quantity > stockQuantity)
            throw new InsufficientStockException(this.productName, quantity, this.stockQuantity);
        this.stockQuantity = stockQuantity - quantity;
    }
}
