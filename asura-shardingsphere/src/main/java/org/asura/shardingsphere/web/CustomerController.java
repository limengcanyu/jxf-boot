package org.asura.shardingsphere.web;

import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;

import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.service.CustomerService;
import org.asura.shardingsphere.web.dto.CreateCustomerRequest;
import org.asura.shardingsphere.web.dto.CustomerResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 客户接口。加密规格下手机号以密文落库，按手机号等值查询仍能命中。
 */
@RestController
@RequestMapping("/api/customers")
public class CustomerController {

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @PostMapping
    public ResponseEntity<CustomerResponse> register(@Valid @RequestBody CreateCustomerRequest request) {
        Customer customer = customerService.register(request.toCommand());
        return ResponseEntity.created(URI.create("/api/customers/" + customer.id()))
                .body(CustomerResponse.from(customer));
    }

    @GetMapping("/{id}")
    public CustomerResponse get(@PathVariable Long id) {
        return CustomerResponse.from(customerService.require(id));
    }

    @GetMapping(params = "mobile")
    public CustomerResponse byMobile(@RequestParam String mobile) {
        return CustomerResponse.from(customerService.findByMobile(mobile));
    }

    @GetMapping
    public List<CustomerResponse> list() {
        return customerService.findAll().stream().map(CustomerResponse::from).toList();
    }

    @GetMapping("/count")
    public long count() {
        return customerService.count();
    }
}
