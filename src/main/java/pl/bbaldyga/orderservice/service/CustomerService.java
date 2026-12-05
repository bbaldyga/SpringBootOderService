package pl.bbaldyga.orderservice.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.bbaldyga.orderservice.dto.CreateCustomerRequest;
import pl.bbaldyga.orderservice.dto.CustomerResponse;
import pl.bbaldyga.orderservice.dto.UpdateCustomerRequest;
import pl.bbaldyga.orderservice.entity.Customer;
import pl.bbaldyga.orderservice.exception.DuplicateEmailException;
import pl.bbaldyga.orderservice.exception.NotFoundException;
import pl.bbaldyga.orderservice.repository.CustomerRepository;

import java.util.List;


@Service
@RequiredArgsConstructor
public class CustomerService {

    private final CustomerRepository customerRepository;

    @Transactional
    public CustomerResponse create(CreateCustomerRequest request) {
        if (customerRepository.existsByEmail(request.email())) {
            throw new DuplicateEmailException(request.email());
        }
        Customer saved = customerRepository.save(new Customer(request.email(), request.name()));
        return CustomerResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public CustomerResponse getById(Long id) {
        Customer customer = customerRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Customer " + id + " not found"));
        return CustomerResponse.from(customer);
    }

    @Transactional(readOnly = true)
    public List<CustomerResponse> getAll() {
        List<Customer> customers = customerRepository.findAll();
        return customers.stream().map(CustomerResponse::from).toList();
    }

    @Transactional
    public CustomerResponse update(Long id,UpdateCustomerRequest request) {

        Customer customer = customerRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Customer " + id + " not found"));
        if(customerRepository.existsByEmailAndIdNot(request.email(),id))
            throw new DuplicateEmailException(request.email());
        customer.changeEmail(request.email());
        customer.changeName(request.name());
        return CustomerResponse.from(customer);
    }

    @Transactional
    public void delete(Long id) {
        Customer customer = customerRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Customer " + id + " not found"));
        customerRepository.delete(customer);
    }
}