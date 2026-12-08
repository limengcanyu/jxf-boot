package org.asura.ddd.structure.user.web.dto;

import org.asura.ddd.structure.user.domain.model.Address;
import org.asura.ddd.structure.user.domain.model.User;

import java.time.Instant;

/** 用户视图。只回必要字段，不含任何凭据类信息。 */
public record UserResponse(String id, String username, String email, String countryCode, String phoneNumber,
                           AddressView address, boolean enabled, Instant createdAt) {

    public static UserResponse from(User user) {
        return new UserResponse(user.id(), user.username(), user.email(),
                user.phoneNumber().countryCode(), user.phoneNumber().number(),
                AddressView.from(user.address()), user.enabled(), user.createdAt());
    }

    public record AddressView(String province, String city, String district, String detail, String zipCode) {

        static AddressView from(Address address) {
            return new AddressView(address.province(), address.city(), address.district(),
                    address.detail(), address.zipCode());
        }
    }
}
