package pl.bbaldyga.orderservice.payment;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import pl.bbaldyga.orderservice.exception.PaymentFailedException;
import pl.bbaldyga.orderservice.exception.PaymentUnavailableException;

import java.math.BigDecimal;

/**
 * Thin client for the external payment service.
 * <ul>
 *   <li>200 with status APPROVED - payment accepted</li>
 *   <li>any 4xx or a different status in the body - payment rejected ({@link PaymentFailedException})</li>
 *   <li>5xx, timeouts, connection errors - service unavailable ({@link PaymentUnavailableException})</li>
 * </ul>
 */
@Component
@EnableConfigurationProperties(PaymentProperties.class)
public class PaymentClient {

    private static final String APPROVED = "APPROVED";

    private final RestClient restClient;

    public PaymentClient(PaymentProperties properties) {
        this.restClient = RestClient.builder()
                .baseUrl(properties.baseUrl())
                .build();
    }

    public void charge(Long orderId, BigDecimal amount) {
        PaymentResponse response;
        try {
            response = restClient.post()
                    .uri("/payments")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new PaymentRequest(orderId, amount))
                    .retrieve()
                    .body(PaymentResponse.class);
        } catch (HttpClientErrorException e) {
            throw new PaymentFailedException(
                    "Payment for order " + orderId + " was rejected (HTTP " + e.getStatusCode().value() + ")");
        } catch (RestClientException e) {
            throw new PaymentUnavailableException("Payment service is unavailable", e);
        }
        if (response == null || !APPROVED.equals(response.status())) {
            throw new PaymentFailedException("Payment for order " + orderId + " was not approved");
        }
    }

    public record PaymentRequest(Long orderId, BigDecimal amount) {
    }

    public record PaymentResponse(String status) {
    }
}
