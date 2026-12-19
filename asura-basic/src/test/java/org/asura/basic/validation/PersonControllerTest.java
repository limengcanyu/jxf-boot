package org.asura.basic.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.asura.basic.dto.ApiResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 两层校验的出口：body 里的 code 必须与 HTTP 状态码成对出现。
 *
 * <p>整改前 {@code save} 失败时回 {@code {"code":400}} + HTTP 200，前端拿到的状态码永远是成功。</p>
 */
class PersonControllerTest {

    private final PersonService personService = mock(PersonService.class);
    private final PersonController controller = new PersonController(personService);

    private static Person person() {
        Person person = new Person();
        person.setName("张三");
        person.setAge(30);
        return person;
    }

    @Test
    @DisplayName("Controller 层校验通过：原样回显对象（校验本身由 @Valid 承担，这里不重做）")
    void validateEchoesPerson() {
        Person person = person();

        ApiResult<Person> result = controller.validate(person);

        assertThat(result.code()).isEqualTo(200);
        assertThat(result.data()).isSameAs(person);
    }

    @Test
    @DisplayName("service 层保存成功：HTTP 200 + code 200")
    void saveSucceeds() {
        when(personService.save(org.mockito.ArgumentMatchers.any())).thenReturn("保存成功");

        ResponseEntity<ApiResult<String>> response = controller.save(person());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().code()).isEqualTo(200);
        assertThat(response.getBody().data()).isEqualTo("保存成功");
    }

    @Test
    @DisplayName("service 层保存失败：HTTP 400 与 code 400 一致，msg 是具体哪项不合法")
    void saveFailsWithBadRequest() {
        when(personService.save(org.mockito.ArgumentMatchers.any())).thenReturn("新增时不能指定 id");

        ResponseEntity<ApiResult<String>> response = controller.save(person());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).isEqualTo("新增时不能指定 id");
        assertThat(response.getBody().data()).isNull();
    }
}