package pl.bbaldyga.orderservice.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockserver.integration.ClientAndServer;
import org.mockserver.socket.PortFactory;
import org.mockserver.verify.VerificationTimes;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import pl.bbaldyga.orderservice.TestcontainersConfiguration;
import pl.bbaldyga.orderservice.entity.Customer;
import pl.bbaldyga.orderservice.entity.Order;
import pl.bbaldyga.orderservice.entity.Product;
import pl.bbaldyga.orderservice.enums.OrderStatus;
import pl.bbaldyga.orderservice.repository.CustomerRepository;
import pl.bbaldyga.orderservice.repository.OrderRepository;
import pl.bbaldyga.orderservice.repository.ProductRepository;
import pl.bbaldyga.orderservice.support.TestAuth;
import pl.bbaldyga.orderservice.support.TestData;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Whole application on a real PostgreSQL (Testcontainers) with real transactions.
 * The payment service is played by an in-process MockServer, tokens come from jwt() (no Keycloak).
 * <p>
 * Requests go through MockMvc, so each service call commits or rolls back for real,
 * unlike in @DataJpaTest where the test transaction wraps everything.
 * Every test creates its own customer and products (unique names), so tests do not depend on each other.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OrderFlowIntegrationTest {

    private static final ClientAndServer paymentServer =
            ClientAndServer.startClientAndServer(PortFactory.findFreePort());

    @DynamicPropertySource
    static void paymentProperties(DynamicPropertyRegistry registry) {
        registry.add("payments.base-url", () -> "http://localhost:" + paymentServer.getPort());
    }

    @AfterAll
    static void stopPaymentServer() {
        paymentServer.stop();
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    OrderRepository orderRepository;

    @BeforeEach
    void resetPaymentServer() {
        paymentServer.reset();
        paymentRespondsWith(200, "{\"status\": \"APPROVED\"}");
    }

    // ---- scenarios ----

    @Test
    void placeOrder_happyPath_createsOrderChargesPaymentAndDecreasesStock() throws Exception {
        Customer customer = newCustomer();
        Product product = newProduct(10);

        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson(customer.getId(), product.getProductName(), 3, "100.00")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.total").value(300.00))
                .andExpect(jsonPath("$.items.length()").value(1));

        assertThat(stockOf(product)).isEqualTo(7);
        assertThat(orderRepository.findByCustomerId(customer.getId())).hasSize(1);
        assertThat(orderRepository.findByCustomerId(customer.getId()))
                .singleElement()
                .extracting(Order::getStatus)
                .isEqualTo(OrderStatus.PAID);
        paymentServer.verify(request().withMethod("POST").withPath("/payments"), VerificationTimes.once());
    }

    @Test
    void placeOrder_insufficientStockOnSecondItem_rollsBackEverything() throws Exception {
        Customer customer = newCustomer();
        Product plenty = newProduct(10);
        Product scarce = newProduct(1);

        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": %d,
                                  "orderItems": [
                                    {"productName": "%s", "quantity": 2, "unitPrice": 10.00},
                                    {"productName": "%s", "quantity": 5, "unitPrice": 10.00}
                                  ]
                                }
                                """.formatted(customer.getId(), plenty.getProductName(), scarce.getProductName())))
                .andExpect(status().isConflict());

        // the first item's stock change must have been rolled back together with the failed second item
        assertThat(stockOf(plenty)).isEqualTo(10);
        assertThat(stockOf(scarce)).isEqualTo(1);
        assertThat(orderRepository.findByCustomerId(customer.getId())).isEmpty();
        paymentServer.verify(request().withPath("/payments"), VerificationTimes.exactly(0));
    }

    @Test
    void placeOrder_paymentRejected_rollsBackOrderThatWasAlreadySaved() throws Exception {
        paymentServer.reset();
        paymentRespondsWith(402, "{\"status\": \"DECLINED\"}");
        Customer customer = newCustomer();
        Product product = newProduct(10);

        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson(customer.getId(), product.getProductName(), 3, "100.00")))
                .andExpect(status().isPaymentRequired());

        // the order was inserted before the payment call, so only a rollback explains why it is gone
        assertThat(orderRepository.findByCustomerId(customer.getId())).isEmpty();
        assertThat(stockOf(product)).isEqualTo(10);
        paymentServer.verify(request().withPath("/payments"), VerificationTimes.once());
    }

    @Test
    void placeOrder_paymentServiceFails_returns503AndRollsBack() throws Exception {
        paymentServer.reset();
        paymentRespondsWith(500, "");
        Customer customer = newCustomer();
        Product product = newProduct(10);

        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson(customer.getId(), product.getProductName(), 1, "100.00")))
                .andExpect(status().isServiceUnavailable());

        assertThat(orderRepository.findByCustomerId(customer.getId())).isEmpty();
        assertThat(stockOf(product)).isEqualTo(10);
    }

    @Test
    void placeOrder_unknownProduct_returns404AndLeavesStockUntouched() throws Exception {
        Customer customer = newCustomer();
        Product existing = newProduct(10);

        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": %d,
                                  "orderItems": [
                                    {"productName": "%s", "quantity": 1, "unitPrice": 10.00},
                                    {"productName": "no-such-product-%s", "quantity": 1, "unitPrice": 10.00}
                                  ]
                                }
                                """.formatted(customer.getId(), existing.getProductName(), UUID.randomUUID())))
                .andExpect(status().isNotFound());

        assertThat(stockOf(existing)).isEqualTo(10);
        assertThat(orderRepository.findByCustomerId(customer.getId())).isEmpty();
    }

    @Test
    void placeOrder_withoutToken_returns401() throws Exception {
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getOrder_afterPlacingIt_returnsItemsFromDatabase() throws Exception {
        Customer customer = newCustomer();
        Product product = newProduct(10);
        long orderId = placeOrder(customer, product, 2, "50.00");

        mockMvc.perform(get("/orders/{id}", orderId).with(TestAuth.user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId))
                .andExpect(jsonPath("$.customerId").value(customer.getId()))
                .andExpect(jsonPath("$.total").value(100.00))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].productName").value(product.getProductName()))
                .andExpect(jsonPath("$.items[0].quantity").value(2));
    }

    @Test
    void customerOrders_arePagedAndSorted() throws Exception {
        Customer customer = newCustomer();
        Product product = newProduct(10);
        placeOrder(customer, product, 1, "10.00");
        placeOrder(customer, product, 1, "30.00");
        placeOrder(customer, product, 1, "20.00");

        mockMvc.perform(get("/customers/{id}/orders", customer.getId())
                        .param("page", "0")
                        .param("size", "2")
                        .param("sort", "total,desc")
                        .with(TestAuth.user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].total").value(30.00))
                .andExpect(jsonPath("$.content[1].total").value(20.00))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));

        mockMvc.perform(get("/customers/{id}/orders", customer.getId())
                        .param("sort", "password,asc")
                        .with(TestAuth.user()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void customerList_isAdminOnly() throws Exception {
        mockMvc.perform(get("/customers").with(TestAuth.user()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/customers").with(TestAuth.admin()))
                .andExpect(status().isOk());
    }

    // ---- helpers ----

    private Customer newCustomer() {
        return customerRepository.save(new Customer("it-" + UUID.randomUUID() + "@example.com", "Integration Test"));
    }

    private Product newProduct(int stock) {
        return productRepository.save(new Product("it-" + UUID.randomUUID(), stock, new BigDecimal("100.00")));
    }

    private int stockOf(Product product) {
        return productRepository.findById(product.getId()).orElseThrow().getStockQuantity();
    }

    private long placeOrder(Customer customer, Product product, int quantity, String unitPrice) throws Exception {
        RequestPostProcessor auth = TestAuth.user();
        MvcResult result = mockMvc.perform(post("/orders")
                        .with(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson(customer.getId(), product.getProductName(), quantity, unitPrice)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.parse(result.getResponse().getContentAsString()).read("$.id", Long.class);
    }

    private void paymentRespondsWith(int statusCode, String body) {
        paymentServer.when(request().withMethod("POST").withPath("/payments"))
                .respond(response()
                        .withStatusCode(statusCode)
                        .withContentType(org.mockserver.model.MediaType.APPLICATION_JSON)
                        .withBody(body));
    }
}
