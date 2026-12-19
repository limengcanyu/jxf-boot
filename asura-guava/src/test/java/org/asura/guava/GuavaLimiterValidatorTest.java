package org.asura.guava;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 启动校验：注解参数写错时让容器起不来，而不是等第一波流量打进来才 500。
 */
class GuavaLimiterValidatorTest {

    private final GuavaLimiterValidator validator =
            new GuavaLimiterValidator(mock(ApplicationContext.class));

    static class Good {
        @GuavaLimiter(permitsPerSecond = 2, timeout = 0)
        public String ok() {
            return "ok";
        }

        public String noAnnotation() {
            return "plain";
        }
    }

    static class ZeroRate {
        @GuavaLimiter(permitsPerSecond = 0, timeout = 0)
        public String bad() {
            return "ok";
        }
    }

    static class NegativeTimeout {
        @GuavaLimiter(permitsPerSecond = 1, timeout = -1)
        public String bad() {
            return "ok";
        }
    }

    @Test
    @DisplayName("启动时自动扫一遍容器里的 @RestController")
    void scansRestControllersOnStartup() {
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBeansWithAnnotation(RestController.class))
                .thenReturn(Map.<String, Object>of("goodController", new Good()));

        assertThatCode(() -> new GuavaLimiterValidator(context).afterSingletonsInstantiated())
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("容器里只要有一个非法注解，启动就失败")
    void failsStartupWhenAnyControllerIsMisconfigured() {
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBeansWithAnnotation(RestController.class))
                .thenReturn(Map.<String, Object>of("zeroController", new ZeroRate()));

        assertThatThrownBy(() -> new GuavaLimiterValidator(context).afterSingletonsInstantiated())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("permitsPerSecond");
    }

    @Test
    @DisplayName("参数合法时启动照常（无注解的方法被跳过）")
    void acceptsValidConfiguration() {
        assertThatCode(() -> validator.validate("goodController", new Good()))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("permitsPerSecond 为 0 直接启动失败，并指出是哪个方法")
    void rejectsZeroPermits() {
        assertThatThrownBy(() -> validator.validate("zeroController", new ZeroRate()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("permitsPerSecond")
                .hasMessageContaining("zeroController#bad");
    }

    @Test
    @DisplayName("timeout 为负直接启动失败")
    void rejectsNegativeTimeout() {
        assertThatThrownBy(() -> validator.validate("timeoutController", new NegativeTimeout()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("timeout")
                .hasMessageContaining("timeoutController#bad");
    }
}
