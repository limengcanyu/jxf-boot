package org.asura.shardingsphere.web;

import java.net.URI;
import java.util.List;

import jakarta.validation.Valid;

import org.asura.shardingsphere.domain.Address;
import org.asura.shardingsphere.service.AddressService;
import org.asura.shardingsphere.web.dto.AddressResponse;
import org.asura.shardingsphere.web.dto.CreateAddressRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 地址接口。分库分表规格下 {@code t_address} 是广播表：写入一次，两个库各一条。
 */
@RestController
@RequestMapping("/api/addresses")
public class AddressController {

    private final AddressService addressService;

    public AddressController(AddressService addressService) {
        this.addressService = addressService;
    }

    @PostMapping
    public ResponseEntity<AddressResponse> add(@Valid @RequestBody CreateAddressRequest request) {
        Address address = addressService.add(request.toCommand());
        return ResponseEntity.created(URI.create("/api/addresses/" + address.id()))
                .body(AddressResponse.from(address));
    }

    @GetMapping
    public List<AddressResponse> list() {
        return addressService.findAll().stream().map(AddressResponse::from).toList();
    }

    @GetMapping("/count")
    public long count() {
        return addressService.count();
    }
}
