package org.asura.database.web;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 没激活任何 profile 时引擎名回 default，而不是空字符串。
 */
class EngineControllerTest {

    @Test
    void emptyProfilesFallBackToDefault() {
        Environment environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[0]);

        EngineController.EngineInfo info = new EngineController(environment).current();

        assertThat(info.engine()).isEqualTo("default");
        assertThat(info.profiles()).isEmpty();
    }
}
