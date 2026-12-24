package org.asura.hutool.service;

import org.asura.hutool.config.HutoolProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Hutool 示例的纯单元测试，不启动 Spring。
 *
 * <p>一半用例在钉"Hutool 不报错但答案是错的"那几种情况：宽松日期解析、脱敏对非法输入原样返回、
 * 未知 type 静默兜底。这些行为不写测试就不会发现——接口全都返回 200。
 */
class HutoolDemoServiceTest {

    private static final String DEMO_KEY = "asura-demo-key!!";

    private final HutoolDemoService service = new HutoolDemoService(properties(DEMO_KEY));

    private static HutoolProperties properties(String aesKey) {
        HutoolProperties properties = new HutoolProperties();
        properties.setAesKey(aesKey);
        properties.setWorkerId(1);
        properties.setDatacenterId(1);
        properties.setOrderNoPrefix("SO");
        return properties;
    }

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
    @DisplayName("订单号前缀来自配置，不是写死的 SO")
    void usesConfiguredOrderNoPrefix() {
        HutoolProperties properties = properties(DEMO_KEY);
        properties.setOrderNoPrefix("ORD");

        assertThat(new HutoolDemoService(properties).nextOrderNo()).startsWith("ORD");
    }

    @Test
    @DisplayName("手机号与身份证脱敏")
    void masksSensitiveFields() {
        assertThat(service.maskMobile("13812345678")).isEqualTo("138****5678");
        assertThat(service.maskIdCard("110101199003071233")).isEqualTo("110***********1233");
    }

    @Test
    @DisplayName("脱敏遇到非法手机号直接报错，不把原值当结果返回")
    void rejectsMaskingInvalidMobile() {
        // DesensitizedUtil.mobilePhone 对非 11 位的输入原样返回，等于没脱敏却返回 200
        assertThatThrownBy(() -> service.maskMobile("123"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("手机号");
    }

    @Test
    @DisplayName("身份证脱敏只校验形状：校验位错的号也能遮住")
    void masksIdCardWithWrongChecksum() {
        // 110101199003071234 的校验位是错的，严格校验会拒；但脱敏的职责是遮住它
        assertThat(service.maskIdCard("110101199003071234")).isEqualTo("110***********1234");
        assertThatThrownBy(() -> service.maskIdCard("abc"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("15 位或 18 位");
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
    @DisplayName("校验类型白名单：不认识的 type 报错，而不是按手机号兜底")
    void rejectsUnknownValidateType() {
        assertThat(service.validate("13812345678", "mobile")).isTrue();
        assertThat(service.validate("dev@example.com", "email")).isTrue();
        assertThat(service.validate("110101199003071233", "citizen-id")).isTrue();
        assertThat(service.validate("110101199003071234", "citizen-id")).isFalse();

        assertThatThrownBy(() -> service.validate("13812345678", "emial"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mobile / email / citizen-id");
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
    @DisplayName("ECB 模式下相同明文得到相同密文——这是可预期的，不是随机 IV")
    void ecbProducesSameCipherForSameInput() {
        // 钉住这个行为，避免有人以为它是 CBC：否则"两次密文不同"会被当成安全特性
        assertThat(service.encrypt("hello")).isEqualTo(service.encrypt("hello"));
    }

    @Test
    @DisplayName("JSONUtil 序列化 POJO 会带上全部字段，Spring 用的也是同一份数据")
    void serializesPojo() {
        String json = service.summaryJson("SO123", "13812345678");

        assertThat(json).contains("\"orderNo\":\"SO123\"").contains("\"mobileMasked\":\"138****5678\"");
        assertThat(service.buildSummary("SO123", "13812345678").getMobileMasked()).isEqualTo("138****5678");
    }

    @Test
    @DisplayName("日期天数差")
    void computesDaysBetween() {
        assertThat(service.daysBetween("2026-12-01", "2026-12-07")).isEqualTo(6);
        assertThat(service.daysBetween("2026-12-01", "2026-12-01")).isZero();
    }

    @Test
    @DisplayName("日期差取绝对值，与先后顺序无关")
    void daysBetweenIsAbsolute() {
        // DateUtil.between 默认 isAbs=true，倒序不会返回负数
        assertThat(service.daysBetween("2026-12-07", "2026-12-01")).isEqualTo(6);
    }

    @Test
    @DisplayName("非法日期报错，不被宽松解析悄悄修正")
    void rejectsInvalidDate() {
        // 不带格式的 DateUtil.parse("2026-13-45") 会得到 2027-02-14，接口照样 200
        assertThatThrownBy(() -> service.daysBetween("2026-13-45", "2026-12-07"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("start");
        assertThatThrownBy(() -> service.daysBetween("2026-12-01", "2026-02-30"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("end");
        assertThatThrownBy(() -> service.daysBetween("abc", "2026-12-07"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("密钥长度不合法时启动即失败，而不是运行到加密才报错")
    void rejectsInvalidKeyLength() {
        assertThatThrownBy(() -> new HutoolDemoService(properties("too-short")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("16/24/32");
    }

    @Test
    @DisplayName("AES-192 / AES-256 也能用：24 与 32 字节密钥各自跑通加解密")
    void accepts24And32ByteKeys() {
        // 那条长度校验写的是 !=16 && !=24 && !=32，只测"too-short"会漏掉后两个分支：
        // 把 24/32 的放行条件写反（比如 && 写成 ||），短密钥照样被拒，感受不到区别
        for (String key : new String[]{"0123456789abcdef01234567", "0123456789abcdef0123456789abcdef"}) {
            HutoolDemoService aes192or256 = new HutoolDemoService(properties(key));
            String cipher = aes192or256.encrypt("hello");
            assertThat(aes192or256.decrypt(cipher)).as("%d 字节密钥", key.length()).isEqualTo("hello");
        }
    }

    @Test
    @DisplayName("密钥与前缀为 null（不是空白）时同样启动期失败")
    void rejectsNullKeyAndNullPrefix() {
        assertThatThrownBy(() -> new HutoolDemoService(properties(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("aes-key");

        HutoolProperties nullPrefix = properties(DEMO_KEY);
        nullPrefix.setOrderNoPrefix(null);
        assertThatThrownBy(() -> new HutoolDemoService(nullPrefix))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("order-no-prefix");
    }

    @Test
    @DisplayName("身份证为 null 时报参数错误，不抛 NPE")
    void rejectsNullIdCard() {
        assertThatThrownBy(() -> service.maskIdCard(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("15 位或 18 位");
    }

    @Test
    @DisplayName("密钥为空、雪花节点号越界、前缀为空都在启动期失败")
    void rejectsInvalidConfiguration() {
        assertThatThrownBy(() -> new HutoolDemoService(properties("")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("aes-key");

        HutoolProperties workerOverflow = properties(DEMO_KEY);
        workerOverflow.setWorkerId(32);
        assertThatThrownBy(() -> new HutoolDemoService(workerOverflow))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("worker-id");

        HutoolProperties datacenterNegative = properties(DEMO_KEY);
        datacenterNegative.setDatacenterId(-1);
        assertThatThrownBy(() -> new HutoolDemoService(datacenterNegative))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("datacenter-id");

        HutoolProperties blankPrefix = properties(DEMO_KEY);
        blankPrefix.setOrderNoPrefix(" ");
        assertThatThrownBy(() -> new HutoolDemoService(blankPrefix))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("order-no-prefix");
    }

    @Test
    @DisplayName("节点号边界 0 与 31 合法：把 `>` 写成 `>=` 会让 31 号节点直接起不来")
    void acceptsNodeIdBoundaries() {
        // 上面那条只测了越界（32 / -1），没测边界本身。边界正好错一格时，
        // "31 号节点启动就抛异常"这种故障只在真实部署分到末位节点时出现。
        HutoolProperties lowest = properties(DEMO_KEY);
        lowest.setWorkerId(0);
        lowest.setDatacenterId(0);
        assertThatCode(() -> new HutoolDemoService(lowest)).doesNotThrowAnyException();

        HutoolProperties highest = properties(DEMO_KEY);
        highest.setWorkerId(31);
        highest.setDatacenterId(31);
        assertThatCode(() -> new HutoolDemoService(highest)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("日期形状必须正好 yyyy-MM-dd：尾随内容、带时分秒、单位数月日都被拒")
    void rejectsNonCanonicalDateShape() {
        // 带格式的 DateUtil.parse 只看开头能匹配，后面写什么都忽略；位数也不严
        for (String bad : new String[]{"2026-12-07xyz", "2026-12-07 10:30:00", "2026-1-5", " 2026-12-07", "2026-12-7x"}) {
            assertThatThrownBy(() -> service.daysBetween(bad, "2026-12-01"))
                    .as("输入 [%s]", bad)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("yyyy-MM-dd");
        }
        // 同一条规则对 end 生效
        assertThatThrownBy(() -> service.daysBetween("2026-12-01", "2026-12-07 23:59:59"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("end");
        // null 走同一个出口，不抛 NPE（@RequestParam 缺参到不了这里，但 service 是 public 的）
        assertThatThrownBy(() -> service.daysBetween(null, "2026-12-01"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("start");
    }

    @Test
    @DisplayName("天数差按日历日算：跨夏令时不会少一天")
    void daysBetweenCountsCalendarDaysAcrossDst() {
        // 原来用 DateUtil.between(..., DateUnit.DAY)：毫秒差 / 86400000 再截断，
        // 美东 2026-03-08 这天只有 23 小时，两个"整天"的差被算成 0
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));

            assertThat(service.daysBetween("2026-03-08", "2026-03-09")).isEqualTo(1);
            assertThat(service.daysBetween("2026-03-07", "2026-03-09")).isEqualTo(2);
            // 秋季回拨那天是 25 小时，同样不能多算一天
            assertThat(service.daysBetween("2026-11-01", "2026-11-02")).isEqualTo(1);
            // 与中国时区下的答案一致，说明与时区无关
            assertThat(service.daysBetween("2026-12-01", "2026-12-07")).isEqualTo(6);
        } finally {
            TimeZone.setDefault(original);
        }
    }
}
