package org.asura.basic.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.asura.basic.dto.ApiResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 审计演示的入口：三个端点都真的调到 service（整改前没有 controller，能力只能靠单测间接验证）。
 */
class AuditControllerTest {

    private final AuditTargetService target = mock(AuditTargetService.class);
    private final AuditController controller = new AuditController(target);

    @Test
    @DisplayName("新增：服务返回值放进 data")
    void add() {
        when(target.addRecord()).thenReturn("success");

        ApiResult<String> result = controller.add();

        assertThat(result.code()).isEqualTo(200);
        assertThat(result.data()).isEqualTo("success");
    }

    @Test
    @DisplayName("更新：同一个响应形状")
    void update() {
        when(target.updateRecord()).thenReturn("success");

        assertThat(controller.update().data()).isEqualTo("success");
    }

    @Test
    @DisplayName("慢调用：控制器不截断、不改写服务的返回")
    void slow() {
        when(target.slowRecord()).thenReturn("slow but success");

        assertThat(controller.slow().data()).isEqualTo("slow but success");
    }
}