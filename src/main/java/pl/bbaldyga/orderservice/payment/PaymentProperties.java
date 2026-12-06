package pl.bbaldyga.orderservice.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "payments")
public record PaymentProperties(String baseUrl) {
}
