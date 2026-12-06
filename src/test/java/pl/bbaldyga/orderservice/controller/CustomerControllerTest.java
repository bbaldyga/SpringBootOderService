package pl.bbaldyga.orderservice.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pl.bbaldyga.orderservice.config.SecurityConfig;
import pl.bbaldyga.orderservice.dto.CreateCustomerRequest;
import pl.bbaldyga.orderservice.dto.UpdateCustomerRequest;
import pl.bbaldyga.orderservice.exception.DuplicateEmailException;
import pl.bbaldyga.orderservice.exception.NotFoundException;
import pl.bbaldyga.orderservice.service.CustomerService;
import pl.bbaldyga.orderservice.support.TestAuth;
import pl.bbaldyga.orderservice.support.TestData;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CustomerRestController.class)
@Import(SecurityConfig.class)
class CustomerControllerTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    CustomerService customerService;

    // SecurityConfig configures a resource server, which needs a JwtDecoder bean.
    // jwt() in the tests bypasses it, so a mock is enough.
    @MockitoBean
    JwtDecoder jwtDecoder;

    // ---- POST /customers ----

    @Test
    void create_asUser_returns201WithLocationAndBody() throws Exception {
        given(customerService.create(any(CreateCustomerRequest.class))).willReturn(TestData.customerResponse());

        mockMvc.perform(post("/customers")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.customerJson()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/customers/1")))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.email").value("jan.kowalski@example.com"))
                .andExpect(jsonPath("$.name").value("Jan Kowalski"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-06T12:00:00Z"));
    }

    @Test
    void create_withoutToken_returns401() throws Exception {
        mockMvc.perform(post("/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.customerJson()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(customerService);
    }

    @Test
    void create_invalidBody_returns400WithFieldErrors() throws Exception {
        mockMvc.perform(post("/customers")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.customerJson("not-an-email", "")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.email").isArray())
                .andExpect(jsonPath("$.errors.name").isArray());

        verifyNoInteractions(customerService);
    }

    @Test
    void create_emptyBody_returns400() throws Exception {
        mockMvc.perform(post("/customers")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.name").exists());
    }

    @Test
    void create_duplicateEmail_returns409() throws Exception {
        given(customerService.create(any(CreateCustomerRequest.class)))
                .willThrow(new DuplicateEmailException("jan.kowalski@example.com"));

        mockMvc.perform(post("/customers")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.customerJson()))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(containsString("jan.kowalski@example.com")));
    }

    // ---- GET /customers/{id} ----

    @Test
    void get_asUser_returns200WithBody() throws Exception {
        given(customerService.getById(1L)).willReturn(TestData.customerResponse());

        mockMvc.perform(get("/customers/1").with(TestAuth.user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.email").value("jan.kowalski@example.com"))
                .andExpect(jsonPath("$.name").value("Jan Kowalski"));
    }

    @Test
    void get_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/customers/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void get_unknownCustomer_returns404() throws Exception {
        given(customerService.getById(99L)).willThrow(new NotFoundException("Customer 99 not found"));

        mockMvc.perform(get("/customers/99").with(TestAuth.user()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Customer 99 not found"));
    }

    // ---- GET /customers (admin only) ----

    @Test
    void getAll_asAdmin_returns200WithList() throws Exception {
        given(customerService.getAll()).willReturn(List.of(TestData.customerResponse()));

        mockMvc.perform(get("/customers").with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].email").value("jan.kowalski@example.com"));
    }

    @Test
    void getAll_asUser_returns403() throws Exception {
        mockMvc.perform(get("/customers").with(TestAuth.user()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(customerService);
    }

    @Test
    void getAll_withoutToken_returns401() throws Exception {
        mockMvc.perform(get("/customers"))
                .andExpect(status().isUnauthorized());
    }

    // ---- PUT /customers/{id} ----

    @Test
    void update_asUser_returns200WithBody() throws Exception {
        given(customerService.update(eq(1L), any(UpdateCustomerRequest.class)))
                .willReturn(TestData.customerResponse());

        mockMvc.perform(put("/customers/1")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.customerJson()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value("Jan Kowalski"));
    }

    @Test
    void update_invalidBody_returns400() throws Exception {
        mockMvc.perform(put("/customers/1")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").exists());

        verifyNoInteractions(customerService);
    }

    @Test
    void update_emailTakenByAnotherCustomer_returns409() throws Exception {
        given(customerService.update(eq(1L), any(UpdateCustomerRequest.class)))
                .willThrow(new DuplicateEmailException("anna.nowak@example.com"));

        mockMvc.perform(put("/customers/1")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.customerJson("anna.nowak@example.com", "Jan Kowalski")))
                .andExpect(status().isConflict());
    }

    @Test
    void update_unknownCustomer_returns404() throws Exception {
        given(customerService.update(eq(99L), any(UpdateCustomerRequest.class)))
                .willThrow(new NotFoundException("Customer 99 not found"));

        mockMvc.perform(put("/customers/99")
                        .with(TestAuth.user())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.customerJson()))
                .andExpect(status().isNotFound());
    }

    // ---- DELETE /customers/{id} (admin only) ----

    @Test
    void delete_asAdmin_returns204() throws Exception {
        mockMvc.perform(delete("/customers/1").with(TestAuth.admin()))
                .andExpect(status().isNoContent());

        verify(customerService).delete(1L);
    }

    @Test
    void delete_asUser_returns403AndDoesNotCallService() throws Exception {
        mockMvc.perform(delete("/customers/1").with(TestAuth.user()))
                .andExpect(status().isForbidden());

        verify(customerService, never()).delete(any());
    }

    @Test
    void delete_unknownCustomer_returns404() throws Exception {
        willThrow(new NotFoundException("Customer 99 not found")).given(customerService).delete(99L);

        mockMvc.perform(delete("/customers/99").with(TestAuth.admin()))
                .andExpect(status().isNotFound());
    }
}
