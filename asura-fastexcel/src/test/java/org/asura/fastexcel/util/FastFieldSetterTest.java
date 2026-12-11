package org.asura.fastexcel.util;

import org.asura.fastexcel.vo.OrderExcelFixedColumnVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("FastFieldSetter：按字段名反射赋值")
class FastFieldSetterTest {

    @Test
    @DisplayName("字符串字段直接赋值")
    void setStringField() {
        OrderExcelFixedColumnVO vo = new OrderExcelFixedColumnVO();
        FastFieldSetter.setFieldValue(vo, "partNumber", "6608107027");

        assertThat(vo.getPartNumber()).isEqualTo("6608107027");
    }

    @Test
    @DisplayName("Long/Integer 字段从字符串自动转换（Excel 单元格只有字符串）")
    void convertNumericFields() {
        OrderExcelFixedColumnVO vo = new OrderExcelFixedColumnVO();
        FastFieldSetter.setFieldValue(vo, "serialNumber", "12");
        FastFieldSetter.setFieldValue(vo, "level", "3");
        FastFieldSetter.setFieldValue(vo, "usageQuantity", "8");

        assertThat(vo.getSerialNumber()).isEqualTo(12L);
        assertThat(vo.getLevel()).isEqualTo(3);
        assertThat(vo.getUsageQuantity()).isEqualTo(8);
    }

    @Test
    @DisplayName("getFieldValue 取回刚写的值")
    void readBack() {
        OrderExcelFixedColumnVO vo = new OrderExcelFixedColumnVO();
        FastFieldSetter.setFieldValue(vo, "pss", "050");

        assertThat(FastFieldSetter.getFieldValue(vo, "pss")).isEqualTo("050");
    }

    @Test
    @DisplayName("批量赋值")
    void batchSet() {
        OrderExcelFixedColumnVO vo = new OrderExcelFixedColumnVO();
        FastFieldSetter.batchSetFieldValues(vo, Map.of(
                "pss", "050",
                "fg", "2600",
                "usageQuantity", "2"));

        assertThat(vo.getPss()).isEqualTo("050");
        assertThat(vo.getFg()).isEqualTo("2600");
        assertThat(vo.getUsageQuantity()).isEqualTo(2);
    }

    @Test
    @DisplayName("字段名写错要明确报错，而不是静默跳过")
    void unknownField() {
        OrderExcelFixedColumnVO vo = new OrderExcelFixedColumnVO();

        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(vo, "notExists", "x"))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("字段不存在");
    }

    @Test
    @DisplayName("空目标或空字段名直接拒绝")
    void blankArgs() {
        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(null, "a", "1"))
                .isInstanceOf(IllegalArgumentException.class);

        OrderExcelFixedColumnVO vo = new OrderExcelFixedColumnVO();
        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(vo, null, "1"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}