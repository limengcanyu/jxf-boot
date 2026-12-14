package org.asura.sentinel;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TestControllerTest {

    @Test
    @DisplayName("/hello/{name} 把名字原样转给 service，不自己做拼装")
    void delegatesToService() {
        TestService service = mock(TestService.class);
        when(service.sayHello("rock")).thenReturn("Hello, rock");
        TestController controller = new TestController();
        ReflectionTestUtils.setField(controller, "service", service);

        assertThat(controller.apiHello("rock")).isEqualTo("Hello, rock");
        verify(service).sayHello("rock");
    }
}
