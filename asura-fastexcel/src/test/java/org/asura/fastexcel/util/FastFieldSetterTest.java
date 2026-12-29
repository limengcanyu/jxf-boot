package org.asura.fastexcel.util;

import org.asura.fastexcel.vo.OrderExcelFixedColumnVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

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
    @DisplayName("文本数字带小数点或千分位时按整数收（Excel 里 1.0 很常见）")
    void acceptsTextNumbersWithDecimalPointOrThousandSeparator() {
        OrderExcelFixedColumnVO vo = new OrderExcelFixedColumnVO();
        FastFieldSetter.setFieldValue(vo, "serialNumber", "1.0");
        FastFieldSetter.setFieldValue(vo, "level", "3.00");
        FastFieldSetter.setFieldValue(vo, "usageQuantity", "1,000");

        assertThat(vo.getSerialNumber()).isEqualTo(1L);
        assertThat(vo.getLevel()).isEqualTo(3);
        assertThat(vo.getUsageQuantity()).isEqualTo(1000);
    }

    @Test
    @DisplayName("基本类型 int/double/boolean 的转换分支")
    void primitiveTypesConvertFromText() {
        TypedVo vo = new TypedVo();

        FastFieldSetter.setFieldValue(vo, "count", "7");
        FastFieldSetter.setFieldValue(vo, "primitiveScore", "1.25");
        FastFieldSetter.setFieldValue(vo, "primitiveEnabled", "true");

        assertThat(vo.getCount()).isEqualTo(7);
        assertThat(vo.getPrimitiveScore()).isEqualTo(1.25);
        assertThat(vo.isPrimitiveEnabled()).isTrue();
    }

    @Test
    @DisplayName("基本类型 long 也能收千分位（Integer/Long 之外的那条分支）")
    void primitiveLongAcceptsThousandSeparator() {
        TypedVo vo = new TypedVo();

        FastFieldSetter.setFieldValue(vo, "primitiveSerial", "2,500");

        assertThat(vo.getPrimitiveSerial()).isEqualTo(2500L);
    }

    @Test
    @DisplayName("真带小数（1.5）填进整数列要明确报错，不静默截断成 1")
    void decimalIntoIntegerFieldRejected() {
        OrderExcelFixedColumnVO vo = new OrderExcelFixedColumnVO();

        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(vo, "level", "1.5"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("level")
                .hasMessageContaining("[1.5]")
                .hasMessageContaining("不是整数");
    }

    @Test
    @DisplayName("非数字文本抛 IllegalArgumentException（400），而不是 NumberFormatException（500）")
    void nonNumericTextIsIllegalArgument() {
        OrderExcelFixedColumnVO vo = new OrderExcelFixedColumnVO();

        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(vo, "serialNumber", "abc"))
                .isInstanceOf(IllegalArgumentException.class)
                .isNotInstanceOf(NumberFormatException.class)
                .hasMessageContaining("[abc]")
                .hasMessageContaining("不是合法的数字");
        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(vo, "level", "1e3x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Double / BigDecimal 的非法文本同样是 IllegalArgumentException")
    void invalidDecimalTextIsIllegalArgument() {
        TypedVo vo = new TypedVo();

        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(vo, "score", "3.14x"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("score");
        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(vo, "amount", "十二"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount");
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

        private long primitiveSerial;

        private double primitiveScore;

        private boolean primitiveEnabled;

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

        long getPrimitiveSerial() {
            return primitiveSerial;
        }

        double getPrimitiveScore() {
            return primitiveScore;
        }

        boolean isPrimitiveEnabled() {
            return primitiveEnabled;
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

    @Test
    @DisplayName("工具类可以被实例化（隐式构造器，JaCoCo 会把类声明行算在它上面）")
    void instantiable() {
        assertThat(new FastFieldSetter()).isNotNull();
    }

    @Test
    @DisplayName("目标是 Object（没有可写字段）时给「字段不存在」，不是 NPE")
    void objectTargetHasNoFields() {
        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(new Object(), "any", "x"))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("字段不存在");
        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(new Object(), "any", "x"))
                .hasRootCauseInstanceOf(NoSuchFieldException.class);
    }

    @Test
    @DisplayName("整数列收到超出 long 范围的文本：报「不是整数或超出范围」，不是 500")
    void outOfLongRangeIsIllegalArgument() {
        TypedVo vo = new TypedVo();

        assertThatThrownBy(() -> FastFieldSetter.setFieldValue(vo, "serial", "9223372036854775808"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("超出范围");
    }

    @Test
    @DisplayName("clearCache 之后重新赋值仍能成功（缓存被清掉不会留下半份状态）")
    void clearCacheDropsFieldEntries() {
        TypedVo vo = new TypedVo();
        FastFieldSetter.setFieldValue(vo, "serial", 1L);

        FastFieldSetter.clearCache(TypedVo.class);

        FastFieldSetter.setFieldValue(vo, "serial", 2L);
        assertThat(vo.getSerial()).isEqualTo(2L);
    }

    @Test
    @DisplayName("clearCache(null) 是空操作")
    void clearCacheNullIsNoOp() {
        FastFieldSetter.clearCache(null);
    }

    @Test
    @DisplayName("clearCache 清的是「这一类 + 它的父类」，别的类的条目一个都不许动")
    void clearCacheScopeIsClassAndItsSuperclasses() throws Exception {
        FastFieldSetter.clearAllCache();
        ChildVo child = new ChildVo();
        FastFieldSetter.setFieldValue(child, "childField", "c");
        FastFieldSetter.setFieldValue(child, "parentField", "p");
        TypedVo other = new TypedVo();
        FastFieldSetter.setFieldValue(other, "serial", 1L);

        String childPrefix = ChildVo.class.getName() + "#";
        String parentPrefix = ParentVo.class.getName() + "#";
        String otherPrefix = TypedVo.class.getName() + "#";
        assertThat(cachedFieldKeys()).anyMatch(key -> key.startsWith(childPrefix))
                .anyMatch(key -> key.startsWith(parentPrefix))
                .anyMatch(key -> key.startsWith(otherPrefix));

        FastFieldSetter.clearCache(ChildVo.class);

        // 少一行递归 -> 父类字段还留在缓存里；removeIf 的 startsWith 被换成 true -> 别的类也被清空
        assertThat(cachedFieldKeys())
                .as("清 ChildVo 应连父类条目一起清掉")
                .noneMatch(key -> key.startsWith(childPrefix))
                .noneMatch(key -> key.startsWith(parentPrefix))
                .as("别的类的缓存不该被连带清掉")
                .anyMatch(key -> key.startsWith(otherPrefix));
    }

    @Test
    @DisplayName("字段读取抛 IllegalAccessException 时统一转 RuntimeException，不把检查异常漏给调用方")
    void wrapsIllegalAccessException() throws Exception {
        Field field = FastFieldSetterTest.class.getDeclaredField("probe");
        IllegalAccessException blocked = new IllegalAccessException("blocked by module system");
        // 这条分支正常 JDK 走不到（getField 已 setAccessible），靠接缝把它逼出来：
        // 一旦兜底被删，调用方拿到的就是检查异常，签名跟着变，编译期才发现
        try (var mocked = mockStatic(FastFieldSetter.class, CALLS_REAL_METHODS)) {
            mocked.when(() -> FastFieldSetter.readField(field, this)).thenThrow(blocked);

            assertThatThrownBy(() -> FastFieldSetter.getFieldValue(this, "probe"))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("字段读取失败：probe")
                    .hasCause(blocked);
        }
    }

    /** 给 {@link #wrapsIllegalAccessException} 用的探测字段，不对应任何业务 VO。 */
    private String probe;

    /** 缓存在私有静态字段里，只能反射看——它就是这个工具类对外承诺的"清干净"的实现面。 */
    @SuppressWarnings("unchecked")
    private static Set<String> cachedFieldKeys() throws Exception {
        Field cache = FastFieldSetter.class.getDeclaredField("FIELD_CACHE");
        cache.setAccessible(true);
        return Set.copyOf(((Map<String, Field>) cache.get(null)).keySet());
    }
}
