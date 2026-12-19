package org.asura.ddd.structure.user.application.dto;

import org.asura.ddd.structure.user.domain.model.Address;
import org.asura.ddd.structure.user.domain.model.PhoneNumber;

/**
 * 注册用户命令。
 * <p>
 * 应用层收的是命令对象，不是 Web 请求体：这样换一个入口（消息、CLI）时，
 * 应用层不需要改，也不用把 Bean Validation 注解带进业务代码。
 */
public record RegisterUserCommand(String username, String email, PhoneNumber phoneNumber, Address address) {
}
