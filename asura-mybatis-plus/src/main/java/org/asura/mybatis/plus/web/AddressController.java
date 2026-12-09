package org.asura.mybatis.plus.web;

import jakarta.validation.Valid;
import org.asura.mybatis.plus.service.AddressService;
import org.asura.mybatis.plus.service.dto.CreateAddressCommand;
import org.asura.mybatis.plus.web.dto.AddressResponse;
import org.asura.mybatis.plus.web.dto.CreateAddressRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 地址挂在用户下：路径里带 userId，就不需要再给一个 userId 请求参数去猜归属。 */
@RestController
@RequestMapping("/api/users/{userId}/addresses")
public class AddressController {

    private final AddressService addressService;

    public AddressController(AddressService addressService) {
        this.addressService = addressService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AddressResponse create(@PathVariable Long userId, @Valid @RequestBody CreateAddressRequest request) {
        return AddressResponse.from(addressService.add(userId,
                new CreateAddressCommand(request.receiver(), request.phone(), request.detail())));
    }

    @GetMapping
    public List<AddressResponse> list(@PathVariable Long userId) {
        return addressService.list(userId).stream().map(AddressResponse::from).toList();
    }
}
