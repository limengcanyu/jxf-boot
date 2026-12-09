package org.asura.batch.web;

import java.util.List;

import org.asura.batch.domain.repository.PersonRepository;
import org.asura.batch.web.dto.PersonResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 导入结果查询：job 跑完到底写进去了什么。
 */
@RestController
@RequestMapping("/api/persons")
public class PersonController {

    private final PersonRepository personRepository;

    public PersonController(PersonRepository personRepository) {
        this.personRepository = personRepository;
    }

    @GetMapping
    public List<PersonResponse> list() {
        return personRepository.findAll().stream()
                .map(PersonResponse::from)
                .toList();
    }
}
