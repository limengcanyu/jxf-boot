package org.asura.basic.validation;

import org.asura.basic.dto.ApiResult;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 参数校验演示的入口 */
@RestController
@RequestMapping("/validation")
public class PersonController {

    private final PersonService personService;

    public PersonController(PersonService personService) {
        this.personService = personService;
    }

    /** Controller 层校验：{@code @Valid @RequestBody}，失败抛 MethodArgumentNotValidException */
    @PostMapping("/validate")
    public ApiResult<Person> validate(@Valid @RequestBody Person person) {
        return ApiResult.ok(person);
    }

    /**
     * 非 Controller 层校验：进入方法前没有任何框架校验，靠 service 自己调 BeanValidator。
     *
     * <p>失败时要把 HTTP 状态码一起改掉。第一版直接 `return ApiResult.fail(400, msg)`，
     * body 里是 {@code {"code":400}}，HTTP 却是 200 —— 和整改前"body 与状态码不一致"是同一个毛病，
     * 只是换了个位置。
     */
    @PostMapping("/save")
    public ResponseEntity<ApiResult<String>> save(@RequestBody Person person) {
        String result = personService.save(person);
        if (result.startsWith("保存成功")) {
            return ResponseEntity.ok(ApiResult.ok(result));
        }
        return ResponseEntity.badRequest().body(ApiResult.fail(400, result));
    }
}
