package org.asura.auto.configuration.app;

import org.asura.auto.configuration.other.OtherGreeter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用自动配置装配出来的 Bean。
 *
 * <p>注入的是 {@link ObjectProvider} 而不是 {@link OtherGreeter} 本身：开关
 * {@code asura.other.enabled=false} 时容器里没有这个 Bean，直接注入会让整个应用起不来。
 * 关掉之后接口返回 503，比启动失败更容易排查。</p>
 */
@RestController
@RequestMapping("/other")
public class OtherController {

    private final ObjectProvider<OtherGreeter> greeterProvider;

    public OtherController(ObjectProvider<OtherGreeter> greeterProvider) {
        this.greeterProvider = greeterProvider;
    }

    /**
     * @param name 名字，缺省 world
     * @return 打招呼的字符串；自动配置关闭时 503
     */
    @GetMapping("/greet")
    public ResponseEntity<String> greet(@RequestParam(defaultValue = "world") String name) {
        OtherGreeter greeter = greeterProvider.getIfAvailable();
        if (greeter == null) {
            return ResponseEntity.status(503).body("asura.other.enabled=false，OtherGreeter 未装配");
        }
        return ResponseEntity.ok(greeter.greet(name));
    }

    /**
     * @return 当前生效的属性；自动配置关闭时 503
     */
    @GetMapping("/properties")
    public ResponseEntity<String> properties() {
        OtherGreeter greeter = greeterProvider.getIfAvailable();
        if (greeter == null) {
            return ResponseEntity.status(503).body("asura.other.enabled=false，OtherGreeter 未装配");
        }
        return ResponseEntity.ok(String.valueOf(greeter.properties()));
    }

}