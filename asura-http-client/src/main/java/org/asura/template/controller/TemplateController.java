package org.asura.template.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * RestTemplate 示例的服务端。
 *
 * <p>两个端点都显式声明了 HTTP 方法。原来用的是不带 method 的 {@code @RequestMapping}，
 * 于是 {@code DELETE /template/getRequestParam?id=1} 也会返回 200——一个"只读查询"被任何动词命中，
 * 缓存、监控、网关的按方法统计全部失真。改成 {@code @GetMapping} / {@code @PostMapping} 之后，
 * 方法不对会得到 405 而不是 200。</p>
 */
@RequestMapping("/template")
@RestController
public class TemplateController {

    @GetMapping("/getRequestParam")
    public Map<String, Object> getRequestParam(@RequestParam Integer id) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", id);
        map.put("tenant_id", "tenant_000001");
        map.put("company_id", "company_000001");
        map.put("company_name", "公司000001");
        return map;
    }

    @PostMapping("/getRequestParamBody")
    public Map<String, Object> getRequestParamBody(@RequestParam Integer id, @RequestBody Map<String, Object> body) {
        body.put("id", id);
        return body;
    }
}
