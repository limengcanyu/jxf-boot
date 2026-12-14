package org.asura.fastexcel.util;

import org.asura.fastexcel.vo.OrderExcelFixedColumnVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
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

    @Test
    @DisplayName("Double/Boolean/BigDecimal 也按字段类型转换")
    void convertsOtherNumericAndBooleanTypes() {
        TypedVo vo = new TypedVo();
        FastFieldSetter.setFieldValue(vo, "score", "3.14");
        FastFieldSetter.setFieldValue(vo, "enabled", "true");
        FastFieldSetter.setFieldValue(vo, "amount", "1.50");

        assertThat(vo.getScore()).isEqualTo(3.14);
        assertThat(vo.getEnabled()).isTrue();
        assertThat(vo.getAmount()).isEqualTo(new BigDecimal("1.50"));
    }

    @Test
    @DisplayName("空文本转数字是置 null，不是抛 NumberFormatException")
    void blankTextBecomesNull() {
        TypedVo vo = new TypedVo();

        FastFieldSetter.setFieldValue(vo, "score", "   ");

        assertThat(vo.getScore()).isNull();
    }

    @Test
    @DisplayName("基本类型收到 null 时保留默认值（单元格空着不代表 0 是错）")
    void primitiveKeepsDefaultOnNull() {
        TypedVo vo = new TypedVo();

        FastFieldSetter.setFieldValue(vo, "count", null);

        assertThat(vo.getCount()).isZero();
    }

    @Test
    @DisplayName("值已经是目标类型就原样写入")
    void keepsAlreadyTypedValue() {
        TypedVo vo = new TypedVo();

        FastFieldSetter.setFieldValue(vo, "serial", 12L);

        assertThat(vo.getSerial()).isEqualTo(12L);
    }

    @Test
    @DisplayName("字段声明在父类上也能赋值")
    void findsInheritedField() {
        ChildVo vo = new ChildVo();

        FastFieldSetter.setFieldValue(vo, "parentField", "fromParent");
        FastFieldSetter.setFieldValue(vo, "childField", "fromChild");

        assertThat(vo.getParentField()).isEqualTo("fromParent");
        assertThat(vo.getChildField()).isEqualTo("fromChild");
    }

    @Test
    @DisplayName("不支持的类型在第一行就抛，不静默写空")
    void unsupportedTypeFailsLoudly() {
        TypedVo vo = new TypedVo();

        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(vo, "legacyDate", "2026-01-01"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Can not set");
    }

    @Test
    @DisplayName("record 的 final 字段写不进去，也必须是明确的异常")
    void finalFieldRejected() {
        FrozenVo vo = new FrozenVo("original");

        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(vo, "name", "changed"))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("字段赋值失败");
        assertThat(vo.name()).isEqualTo("original");
    }

    @Test
    @DisplayName("getFieldValue 的空参直接拒绝")
    void getFieldValueBlankArgs() {
        assertThatThrownBy(() -> FastFieldSetter.getFieldValue(null, "a"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FastFieldSetter.getFieldValue(new TypedVo(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("批量赋值的空参是 no-op，不炸")
    void batchSetBlankArgs() {
        FastFieldSetter.batchSetFieldValues(null, Map.of("a", "1"));
        FastFieldSetter.batchSetFieldValues(new TypedVo(), null);
        FastFieldSetter.batchSetFieldValues(new TypedVo(), Map.of());
    }

    @Test
    @DisplayName("清缓存：null 安全、清完还能继续读写")
    void clearCacheKeepsWorking() {
        FastFieldSetter.clearCache(null);
        FastFieldSetter.setFieldValue(new TypedVo(), "serial", "7");
        FastFieldSetter.clearAllCache();
        FastFieldSetter.clearCache(ChildVo.class);

        TypedVo vo = new TypedVo();
        FastFieldSetter.setFieldValue(vo, "serial", "9");

        assertThat(vo.getSerial()).isEqualTo(9L);
        assertThat(FastFieldSetter.getFieldValue(vo, "serial")).isEqualTo(9L);
    }

    @Test
    @DisplayName("getFieldValue 字段名写错也明确报错")
    void getFieldValueUnknownField() {
        assertThatThrownBy(() -> FastFieldSetter.getFieldValue(new TypedVo(), "notExists"))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("字段不存在");
    }

    @Test
    @DisplayName("批量赋值里有一个字段名写错，异常要带上是哪个字段")
    void batchSetUnknownField() {
        assertThatThrownBy(() -> FastFieldSetter.batchSetFieldValues(new TypedVo(),
                Map.of("serial", "1", "notExists", "x")))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("批量赋值失败");
    }

    /** 各种目标类型各来一个，覆盖 coerce 的分支 */
    static class TypedVo {

        private Double score;

        private Boolean enabled;

        private BigDecimal amount;

        private int count;

        private Long serial;

        private java.util.Date legacyDate;

        Double getScore() {
            return score;
        }

        Boolean getEnabled() {
            return enabled;
        }

        BigDecimal getAmount() {
            return amount;
        }

        int getCount() {
            return count;
        }

        Long getSerial() {
            return serial;
        }
    }

    static class ParentVo {

        private String parentField;

        String getParentField() {
            return parentField;
        }
    }

    static class ChildVo extends ParentVo {

        private String childField;

        String getChildField() {
            return childField;
        }
    }

    record FrozenVo(String name) {
    }
}