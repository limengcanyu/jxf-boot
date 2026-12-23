package org.asura.netty;

import org.asura.netty.dto.UserMessage;
import org.asura.netty.utils.JsonUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JSON 工具的往返与失败行为。
 *
 * <p>原来出错抛裸 {@code RuntimeException}，报错信息只有一句 {@code "object to json exception"}，
 * 报文和根因都丢了。
 */
class JsonUtilsTest {

    @Test
    @DisplayName("序列化再反序列化能拿回同样的对象")
    void roundTrip() {
        UserMessage original = new UserMessage("张三", 21);

        String json = JsonUtils.toJson(original);
        UserMessage parsed = JsonUtils.fromJson(json, UserMessage.class);

        assertThat(json).isEqualTo("{\"name\":\"张三\",\"age\":21,\"address\":null}");
        assertThat(parsed).isEqualTo(original);
    }

    @Test
    @DisplayName("缺 address 字段也能解析，address 为 null")
    void missingOptionalField() {
        UserMessage parsed = JsonUtils.fromJson("{\"name\":\"赵四\",\"age\":30}", UserMessage.class);

        assertThat(parsed.name()).isEqualTo("赵四");
        assertThat(parsed.age()).isEqualTo(30);
        assertThat(parsed.address()).isNull();
    }

    @Test
    @DisplayName("多出来的字段不炸：Jackson 3 默认忽略未知字段，跨版本升级时老报文仍能解")
    void unknownFieldIsIgnored() {
        // Jackson 2 的默认值是 FAIL_ON_UNKNOWN_PROPERTIES=true，这里会抛；Jackson 3 翻成了 false。
        // 对 netty 这种"客户端可能比服务端旧"的链路是好事，但它是行为变化，必须钉住。
        UserMessage parsed = JsonUtils.fromJson("{\"name\":\"李四\",\"age\":30,\"vip\":true}", UserMessage.class);

        assertThat(parsed.name()).isEqualTo("李四");
        assertThat(parsed.age()).isEqualTo(30);
    }

    @Test
    @DisplayName("非法报文抛 IllegalArgumentException，异常里带原始报文")
    void invalidJsonCarriesPayload() {
        assertThatThrownBy(() -> JsonUtils.fromJson("not-a-json", UserMessage.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not-a-json")
                .hasMessageContaining("UserMessage");
    }

    @Test
    @DisplayName("类型不匹配也走同一个异常类型，调用方不用分情况")
    void wrongType() {
        // 用 age 而不是 name：Jackson 默认会把数字 123 强转成字符串 "123"，
        // 拿 name 试根本不会失败（这一条最初就是这么写错的）
        assertThatThrownBy(() -> JsonUtils.fromJson("{\"name\":\"张三\",\"age\":\"abc\"}", UserMessage.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("反序列化失败");
    }

    @Test
    @DisplayName("序列化失败也抛 IllegalArgumentException，异常里带对象内容")
    void toJsonFailureCarriesValue() {
        // 自引用对象：Jackson 会报 "Direct self-reference leading to cycle"，
        // 这条路径原来被包成裸 RuntimeException，外层只能看到一句 "object to json exception"
        SelfReferring cyclic = new SelfReferring();

        assertThatThrownBy(() -> JsonUtils.toJson(cyclic))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("序列化失败")
                .hasMessageContaining("SelfReferring");
    }

    @Test
    @DisplayName("withAddress 不改原对象")
    void withAddressIsCopy() {
        UserMessage original = new UserMessage("王五", 21);

        UserMessage withAddress = original.withAddress("上海市宝山区");

        assertThat(original.address()).isNull();
        assertThat(withAddress.address()).isEqualTo("上海市宝山区");
        assertThat(withAddress.name()).isEqualTo("王五");
    }

    /** 只为触发序列化失败 */
    public static final class SelfReferring {

        public SelfReferring getSelf() {
            return this;
        }
    }
}