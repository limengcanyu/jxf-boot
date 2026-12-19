package org.asura.database.service.dto;

/**
 * 新增用户入参。
 */
public record CreateUserCommand(String name, Integer age, String email) {
}
