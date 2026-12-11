package org.asura.skywalking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * SkyWalking 接入示例。
 *
 * <p>整改前这个类自己挂了 {@code @RestController} + {@code @RequestMapping("/")}，
 * 再在方法上写 {@code @GetMapping("/hello")}——拼出来是 {@code //hello}。
 * 实测 {@code GET //hello} 落到静态资源处理器，抛
 * {@code NoResourceFoundException: No static resource hello for request '//hello'}，
 * 又被兜底的 {@code @ExceptionHandler(Exception.class)} 变成 500。
 * 启动类就是启动类，接口放进 controller 包。
 */
@SpringBootApplication
public class AsuraSkywalkingApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraSkywalkingApplication.class, args);
    }
}
