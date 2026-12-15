package org.asura.flaw.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 这个控制器是空壳——顺带说明"示例接口没写"也是要钉住的现状。
 *
 * <p>它存在的意义只是演示 {@code @RestController} + 路径前缀，没有任何方法；
 * 如果哪天有人往里加接口却没写测试，这里的断言会提醒他改文档。
 */
class ExampleTableControllerTest {

    @Test
    @DisplayName("是 @RestController，路径前缀 /example-table，且当前没有任何端点")
    void isAnEmptyRestController() {
        ExampleTableController controller = new ExampleTableController();

        assertThat(controller.getClass().getAnnotation(RestController.class)).isNotNull();
        assertThat(controller.getClass().getAnnotation(RequestMapping.class).value())
                .containsExactly("/example-table");
        // 只数自己声明的方法：JaCoCo 插桩会往类里塞一个 $jacocoInit，不能算成"有端点"
        assertThat(Arrays.stream(controller.getClass().getDeclaredMethods())
                .map(Method::getName)
                .filter(name -> !name.startsWith("$"))
                .toList()).isEmpty();
    }
}