package org.asura.netty.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SendResult 是接口的对外契约：字段名就是 JSON key，改名等于改接口。
 */
@DisplayName("SendResult：接口出参契约")
class SendResultTest {

    @Test
    @DisplayName("三个字段按 mode / name / reply 输出")
    void exposesExpectedFields() {
        SendResult result = new SendResult("temporary", "张三", "{\"address\":\"上海市宝山区\"}");

        assertThat(result.mode()).isEqualTo("temporary");
        assertThat(result.name()).isEqualTo("张三");
        assertThat(result.reply()).contains("上海市宝山区");
    }

    @Test
    @DisplayName("同值即相等，便于断言回包")
    void valueEquality() {
        assertThat(new SendResult("persistent", "赵四", "{}"))
                .isEqualTo(new SendResult("persistent", "赵四", "{}"));
    }

}