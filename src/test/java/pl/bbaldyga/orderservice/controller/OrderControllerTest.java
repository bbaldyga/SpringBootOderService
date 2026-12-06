package pl.bbaldyga.orderservice.controller;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.config.EnableSpringDataWebSupport;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pl.bbaldyga.orderservice.config.SecurityConfig;
import pl.bbaldyga.orderservice.dto.CreateOrderRequest;
import pl.bbaldyga.orderservice.exception.InsufficientStockException;
import pl.bbaldyga.orderservice.exception.InvalidSortException;
import pl.bbaldyga.orderservice.exception.NotFoundException;
import pl.bbaldyga.orderservice.exception.PaymentFailedException;
import pl.bbaldyga.orderservice.exception.PaymentUnavailableException;
import pl.bbaldyga.orderservice.service.OrderService;
import pl.bbaldyga.orderservice.support.TestAuth;
import pl.bbaldyga.orderservice.support.TestData;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderController.class)
@Import(SecurityConfig.class)
class OrderControllerTest {

    /**
     * Makes sure Pageable method arguments (?page=&size=&sort=) are resolved in this test slice.
     * If your slice already provides it, this is harmless.
     */
    @TestConfiguration
    @EnableSpringDataWebSupport
    static class PageableSupport {
    }

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    OrderService orderService;

    @MockitoBean
    JwtDecoder jwtDecoder;

    // ---- POST /orders ----

    @Test
    void create_asUser_returns201WithLocationAndFullBody() throws Exception {
        given(orderService.create(any(CreateOrderRequest.class))).willReturn(TestData.orderResponse());

        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/orders/5")))
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.customerId").value(1))
                .andExpect(jsonPath("$.status").value("NEW"))
                .andExpect(jsonPath("$.total").value(3678.99))
                .andExpect(jsonPath("$.createdAt").value("2026-12-06T12:00:00Z"))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].productName").value("Laptop"))
                .andExpect(jsonPath("$.items[0].quantity").value(1))
                .andExpect(jsonPath("$.items[0].unitPrice").value(3499.99))
                .andExpect(jsonPath("$.items[1].productName").value("Mysz"))
                .andExpect(jsonPath("$.items[1].quantity").value(2))
                .andExpect(jsonPath("$.items[1].unitPrice").value(89.50));
    }

    @Test
    void create_withoutToken_returns401() throws Exception {
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(orderService);
    }

    @Test
    void create_emptyItems_returns400() throws Exception {
        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 1, "orderItems": []}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors.orderItems").exists());

        verifyNoInteractions(orderService);
    }

    @Test
    void create_invalidItem_returns400WithNestedFieldErrors() throws Exception {
        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": 1,
                                  "orderItems": [
                                    {"productName": "", "quantity": 0, "unitPrice": -1}
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['orderItems[0].productName']").exists())
                .andExpect(jsonPath("$.errors['orderItems[0].quantity']").exists())
                .andExpect(jsonPath("$.errors['orderItems[0].unitPrice']").exists());

        verifyNoInteractions(orderService);
    }

    @Test
    void create_missingCustomerId_returns400() throws Exception {
        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderItems": [{"productName": "Laptop", "quantity": 1, "unitPrice": 10}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.customerId").exists());
    }

    @Test
    void create_unknownCustomer_returns404() throws Exception {
        given(orderService.create(any(CreateOrderRequest.class)))
                .willThrow(new NotFoundException("Customer 1 not found"));

        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Customer 1 not found"));
    }

    @Test
    void create_insufficientStock_returns409() throws Exception {
        given(orderService.create(any(CreateOrderRequest.class)))
                .willThrow(new InsufficientStockException("Laptop", 5, 2));

        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson()))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(containsString("Laptop")));
    }

    @Test
    void create_paymentRejected_returns402() throws Exception {
        given(orderService.create(any(CreateOrderRequest.class)))
                .willThrow(new PaymentFailedException("Payment for order 5 was rejected (HTTP 402)"));

        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson()))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.detail").value(containsString("rejected")));
    }

    @Test
    void create_paymentServiceDown_returns503() throws Exception {
        given(orderService.create(any(CreateOrderRequest.class)))
                .willThrow(new PaymentUnavailableException("Payment service is unavailable", new RuntimeException()));

        mockMvc.perform(post("/orders")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.orderJson()))
                .andExpect(status().isServiceUnavailable());
    }

    // ---- GET /orders/{id} ----

    @Test
    void get_asUser_returns200WithItems() throws Exception {
        given(orderService.getById(5L)).willReturn(TestData.orderResponse());

        mockMvc.perform(get("/orders/5").with(TestAuth.user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.status").value("NEW"))
                .andExpect(jsonPath("$.total").value(3678.99))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].productName").value("Laptop"));
    }

    @Test
    void get_unknownOrder_returns404() throws Exception {
        given(orderService.getById(99L)).willThrow(new NotFoundException("Order 99 not found"));

        mockMvc.perform(get("/orders/99").with(TestAuth.user()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Order 99 not found"));
    }

    @Test
    void get_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/orders/5"))
                .andExpect(status().isUnauthorized());
    }

    // ---- GET /customers/{customerId}/orders ----

    @Test
    void customerOrders_returnsPageAndPassesPagingParameters() throws Exception {
        given(orderService.getSummariesByCustomer(eq(1L), any(Pageable.class)))
                .willReturn(new PageImpl<>(
                        List.of(TestData.orderSummary()),
                        PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "createdAt")),
                        1));

        mockMvc.perform(get("/customers/1/orders")
                        .param("page", "0")
                        .param("size", "10")
                        .param("sort", "createdAt,desc")
                        .with(TestAuth.user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[0].status").value("NEW"))
                .andExpect(jsonPath("$.content[0].total").value(3678.99))
                .andExpect(jsonPath("$.totalElements").value(1));

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(orderService).getSummariesByCustomer(eq(1L), captor.capture());
        assertThat(captor.getValue().getPageNumber()).isZero();
        assertThat(captor.getValue().getPageSize()).isEqualTo(10);
        assertThat(captor.getValue().getSort().getOrderFor("createdAt").getDirection())
                .isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void customerOrders_forbiddenSortField_returns400() throws Exception {
        given(orderService.getSummariesByCustomer(eq(1L), any(Pageable.class)))
                .willThrow(new InvalidSortException("Sorting by 'password' is not allowed"));

        mockMvc.perform(get("/customers/1/orders")
                        .param("sort", "password,asc")
                        .with(TestAuth.user()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("password")));
    }

    @Test
    void customerOrders_unknownCustomer_returns404() throws Exception {
        given(orderService.getSummariesByCustomer(eq(99L), any(Pageable.class)))
                .willThrow(new NotFoundException("Customer 99 not found"));

        mockMvc.perform(get("/customers/99/orders").with(TestAuth.user()))
                .andExpect(status().isNotFound());
    }

    @Test
    void customerOrders_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/customers/1/orders"))
                .andExpect(status().isUnauthorized());
    }
}
