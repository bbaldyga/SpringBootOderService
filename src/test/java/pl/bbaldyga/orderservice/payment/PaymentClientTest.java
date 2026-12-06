package pl.bbaldyga.orderservice.payment;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockserver.integration.ClientAndServer;
import org.mockserver.model.MediaType;
import org.mockserver.socket.PortFactory;
import org.mockserver.verify.VerificationTimes;
import pl.bbaldyga.orderservice.exception.PaymentFailedException;
import pl.bbaldyga.orderservice.exception.PaymentUnavailableException;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;
import static org.mockserver.model.JsonBody.json;

/**
 * The real PaymentClient talks over HTTP to an in-process MockServer that plays the payment service.
 * No Spring context needed.
 */
class PaymentClientTest {

    private static ClientAndServer mockServer;

    private PaymentClient paymentClient;

    @BeforeAll
    static void startServer() {
        mockServer = ClientAndServer.startClientAndServer(PortFactory.findFreePort());
    }

    @AfterAll
    static void stopServer() {
        mockServer.stop();
    }

    @BeforeEach
    void setUp() {
        mockServer.reset();
        paymentClient = new PaymentClient(new PaymentProperties("http://localhost:" + mockServer.getPort()));
    }

    @Test
    void charge_approved_sendsExpectedRequestAndDoesNotThrow() {
        mockServer.when(request()
                        .withMethod("POST")
                        .withPath("/payments")
                        .withBody(json("{\"orderId\": 42, \"amount\": 3678.99}")))
                .respond(response()
                        .withStatusCode(200)
                        .withContentType(MediaType.APPLICATION_JSON)
                        .withBody("{\"status\": \"APPROVED\"}"));

        assertThatCode(() -> paymentClient.charge(42L, new BigDecimal("3678.99")))
                .doesNotThrowAnyException();

        mockServer.verify(request().withMethod("POST").withPath("/payments"), VerificationTimes.once());
    }

    @Test
    void charge_httpPaymentRequired_throwsPaymentFailed() {
        mockServer.when(request().withMethod("POST").withPath("/payments"))
                .respond(response()
                        .withStatusCode(402)
                        .withContentType(MediaType.APPLICATION_JSON)
                        .withBody("{\"status\": \"DECLINED\"}"));

        assertThatThrownBy(() -> paymentClient.charge(42L, new BigDecimal("10.00")))
                .isInstanceOf(PaymentFailedException.class)
                .hasMessageContaining("42");
    }

    @Test
    void charge_okButDeclinedInBody_throwsPaymentFailed() {
        mockServer.when(request().withMethod("POST").withPath("/payments"))
                .respond(response()
                        .withStatusCode(200)
                        .withContentType(MediaType.APPLICATION_JSON)
                        .withBody("{\"status\": \"DECLINED\"}"));

        assertThatThrownBy(() -> paymentClient.charge(42L, new BigDecimal("10.00")))
                .isInstanceOf(PaymentFailedException.class);
    }

    @Test
    void charge_serverError_throwsPaymentUnavailable() {
        mockServer.when(request().withMethod("POST").withPath("/payments"))
                .respond(response().withStatusCode(500));

        assertThatThrownBy(() -> paymentClient.charge(42L, new BigDecimal("10.00")))
                .isInstanceOf(PaymentUnavailableException.class);
    }

    @Test
    void charge_serviceNotReachable_throwsPaymentUnavailable() {
        PaymentClient clientWithoutServer =
                new PaymentClient(new PaymentProperties("http://localhost:" + PortFactory.findFreePort()));

        assertThatThrownBy(() -> clientWithoutServer.charge(42L, new BigDecimal("10.00")))
                .isInstanceOf(PaymentUnavailableException.class);
    }
}
