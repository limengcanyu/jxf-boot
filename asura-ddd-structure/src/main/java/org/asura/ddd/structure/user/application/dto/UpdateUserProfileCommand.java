package org.asura.ddd.structure.user.application.dto;

import org.asura.ddd.structure.user.domain.model.Address;
import org.asura.ddd.structure.user.domain.model.PhoneNumber;

/** 修改用户资料命令。用户名不可改，所以命令里没有它。 */
public record UpdateUserProfileCommand(String email, PhoneNumber phoneNumber, Address address) {
}
