package org.asura.basic.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("操作类型：枚举替代 int 常量")
class OperationalTypeTest {

    @Test
    @DisplayName("每种类型都有中文名，不再出现空串")
    void everyTypeHasLabel() {
        assertThat(OperationalType.values())
                .hasSize(3)
                .allSatisfy(type -> assertThat(type.label()).isNotBlank());
    }

    @Test
    @DisplayName("中文名与常量一一对应")
    void labels() {
        assertThat(OperationalType.ADD.label()).isEqualTo("新增");
        assertThat(OperationalType.UPDATE.label()).isEqualTo("更新");
        assertThat(OperationalType.DELETE.label()).isEqualTo("删除");
    }

    @Test
    @DisplayName("注解的 type 没有默认值：写注解时必须明确选一个类型")
    void annotationRequiresType() throws NoSuchMethodException {
        assertThat(OperationalAudit.class.getMethod("type").getDefaultValue()).isNull();
    }
}
