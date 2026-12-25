package org.asura.batch.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.asura.batch.domain.Person;
import org.asura.batch.domain.repository.PersonRepository;
import org.asura.batch.web.dto.PersonResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 导入结果查询接口：仓储返回什么就吐什么，不额外过滤、不丢行。
 */
class PersonControllerTest {

    private final PersonRepository personRepository = mock(PersonRepository.class);

    private final PersonController controller = new PersonController(personRepository);

    @Test
    @DisplayName("按仓储返回的原样映射成响应体，行数与顺序都不变")
    void listMapsRepositoryResult() {
        when(personRepository.findAll()).thenReturn(List.of(
                new Person("张", "三", 30),
                new Person("李", "四", 25)));

        List<PersonResponse> responses = controller.list();

        // 返回空列表时"导入成功但页面什么都没有"，和真没数据的表现一样，所以必须断内容
        assertThat(responses).hasSize(2);
        assertThat(responses.get(0).firstName()).isEqualTo("张");
        assertThat(responses.get(0).age()).isEqualTo(30);
        assertThat(responses.get(1).lastName()).isEqualTo("四");
    }

    @Test
    @DisplayName("仓储没有数据时返回空列表，不返回 null")
    void emptyRepositoryYieldsEmptyList() {
        when(personRepository.findAll()).thenReturn(List.of());

        assertThat(controller.list()).isEmpty();
    }
}