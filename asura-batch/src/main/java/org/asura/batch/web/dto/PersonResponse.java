package org.asura.batch.web.dto;

import org.asura.batch.domain.Person;

/**
 * 导入结果里的一行。
 */
public record PersonResponse(String firstName, String lastName, int age) {

    public static PersonResponse from(Person person) {
        return new PersonResponse(person.firstName(), person.lastName(), person.age());
    }
}
