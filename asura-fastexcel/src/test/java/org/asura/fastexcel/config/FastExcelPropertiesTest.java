package org.asura.fastexcel.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("FastExcelProperties：边界参数兜底")
class FastExcelPropertiesTest {

    @Test
    @DisplayName("显式值原样保留")
    void keepExplicitValues() {
        FastExcelProperties properties = new FastExcelProperties(100, 5);

        assertThat(properties.maxRows()).isEqualTo(100);
        assertThat(properties.maxErrorRows()).isEqualTo(5);
    }

    @Test
    @DisplayName("行数上限非正数回到 50000")
    void fallbackMaxRows() {
        assertThat(new FastExcelProperties(0, 1).maxRows()).isEqualTo(50000);
        assertThat(new FastExcelProperties(-3, 1).maxRows()).isEqualTo(50000);
    }

    @Test
    @DisplayName("错误回显行数非正数回到 20")
    void fallbackMaxErrorRows() {
        assertThat(new FastExcelProperties(1, 0).maxErrorRows()).isEqualTo(20);
        assertThat(new FastExcelProperties(1, -1).maxErrorRows()).isEqualTo(20);
    }
}