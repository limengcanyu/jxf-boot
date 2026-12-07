package org.asura.hutool.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Hutool 示例的纯单元测试，不启动 Spring。
 */
class HutoolDemoServiceTest {

    private final HutoolDemoService service = new HutoolDemoService("asura-demo-key!!");

    @Test
    @DisplayName("雪花发号：前缀正确且 1000 次不重复")
    void generatesUniqueOrderNo() {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String no = service.nextOrderNo();
            assertThat(no).startsWith("SO");
            ids.add(no);
        }
        assertThat(ids).hasSize(1000);
    }

    @Test
    @DisplayName("手机号与身份证脱敏")
    void masksSensitiveFields() {
        assertThat(service.maskMobile("13812345678")).isEqualTo("138****5678");
        assertThat(service.maskIdCard("110101199003071234")).isEqualTo("110***********1234");
    }

    @Test
    @DisplayName("手机号与邮箱校验")
    void validatesFormat() {
        assertThat(service.isMobile("13812345678")).isTrue();
        assertThat(service.isMobile("12345")).isFalse();
        assertThat(service.isEmail("dev@example.com")).isTrue();
        assertThat(service.isEmail("dev@")).isFalse();
    }

    @Test
    @DisplayName("AES 加解密往返一致，密文与明文不同")
    void encryptsAndDecrypts() {
        String plain = "13812345678";
        String cipher = service.encrypt(plain);

        assertThat(cipher).isNotEqualTo(plain).isNotBlank();
        assertThat(service.decrypt(cipher)).isEqualTo(plain);
    }

    @Test
    @DisplayName("JSONUtil 序列化 POJO 会带上全部字段")
    void serializesPojo() {
        String json = service.summaryJson("SO123", "13812345678");

        assertThat(json).contains("\"orderNo\":\"SO123\"").contains("\"mobileMasked\":\"138****5678\"");
    }

    @Test
    @DisplayName("日期天数差")
    void computesDaysBetween() {
        assertThat(service.daysBetween("2026-12-01", "2026-12-07")).isEqualTo(6);
    }

    @Test
    @DisplayName("密钥长度不合法时启动即失败，而不是运行到加密才报错")
    void rejectsInvalidKeyLength() {
        assertThatThrownBy(() -> new HutoolDemoService("too-short"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("16/24/32");
    }
}
