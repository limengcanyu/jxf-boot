package org.asura.hutool.service;

import cn.hutool.core.date.DateException;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.lang.Snowflake;
import cn.hutool.core.lang.Validator;
import cn.hutool.core.util.DesensitizedUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.crypto.Mode;
import cn.hutool.crypto.Padding;
import cn.hutool.crypto.symmetric.AES;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.asura.hutool.config.HutoolProperties;
import org.asura.hutool.domain.OrderSummary;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

/**
 * Hutool 在生产里最常用的几件事：发号、脱敏、校验、对称加密、JSON。
 *
 * <p>这一层刻意把非法输入的边界收在这里：Hutool 有几个工具方法遇到不合法入参不是报错，
 * 而是返回原值或一个被"修正"过的结果，接口层面看不出异常，调用方却拿到了错的答案。
 */
@Slf4j
@Service
public class HutoolDemoService {

    /** 日期入参唯一支持的格式 */
    public static final String DATE_PATTERN = "yyyy-MM-dd";

    /**
     * 身份证的"形状"：15 位纯数字，或 17 位数字 + 数字/X。
     *
     * <p>这里故意不用 {@code Validator.isCitizenId}——它会连校验位一起算，校验位对不上的历史脏数据
     * 会被判非法。脱敏的职责是把该遮的遮住，不是判断这个号真不真；用严格校验等于让脏数据
     * "遮不了"变成 400。真要严格校验请走 {@link #validate(String, String)} 的 {@code citizen-id}。
     */
    private static final Pattern ID_CARD_SHAPE = Pattern.compile("^(?:\\d{15}|\\d{17}[\\dXx])$");

    /** 日期入参的"形状"：必须正好 4-2-2 位。见 {@link #parseDate} 对宽松解析的说明 */
    private static final Pattern DATE_SHAPE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

    /** 雪花 ID 的 workerId / datacenterId 都是 5 位，0~31 */
    private static final int SNOWFLAKE_MAX_NODE = 31;

    private final Snowflake snowflake;
    private final AES aes;
    private final String orderNoPrefix;

    public HutoolDemoService(HutoolProperties properties) {
        String aesKey = properties.getAesKey();
        if (aesKey == null || aesKey.isBlank()) {
            throw new IllegalStateException("asura.hutool.aes-key 不能为空");
        }
        byte[] key = aesKey.getBytes(StandardCharsets.UTF_8);
        if (key.length != 16 && key.length != 24 && key.length != 32) {
            throw new IllegalStateException("AES 密钥必须是 16/24/32 字节，当前 " + key.length + " 字节");
        }
        requireNodeRange(properties.getWorkerId(), "worker-id");
        requireNodeRange(properties.getDatacenterId(), "datacenter-id");
        String prefix = properties.getOrderNoPrefix();
        if (prefix == null || prefix.isBlank()) {
            throw new IllegalStateException("asura.hutool.order-no-prefix 不能为空");
        }

        // 加密模式写成显式的 Mode/Padding：SecureUtil.aes(key) 得到的是同一个组合，
        // 但那行代码读不出"其实是 ECB"，换人接手时容易以为它是带随机 IV 的安全模式。
        this.aes = new AES(Mode.ECB, Padding.PKCS5Padding, key);
        this.snowflake = IdUtil.getSnowflake(properties.getWorkerId(), properties.getDatacenterId());
        this.orderNoPrefix = prefix;
    }

    private static void requireNodeRange(long value, String name) {
        if (value < 0 || value > SNOWFLAKE_MAX_NODE) {
            throw new IllegalStateException(
                    "asura.hutool." + name + " 必须在 0~" + SNOWFLAKE_MAX_NODE + " 之间，当前 " + value);
        }
    }

    /** 订单号：前缀 + 雪花 ID，可直接落库做主键 */
    public String nextOrderNo() {
        return orderNoPrefix + snowflake.nextIdStr();
    }

    /**
     * 手机号脱敏：138****5678。
     *
     * <p>{@code DesensitizedUtil.mobilePhone} 只在长度正好 11 时替换中间四位，其它长度原样返回——
     * 也就是说传错格式时它不报错、也不脱敏，接口照样 200 并把原值回给调用方。所以这里先校验形状。
     * 异常消息里不带原值，避免号码顺着错误响应或日志流出去。
     */
    public String maskMobile(String mobile) {
        if (!Validator.isMobile(mobile)) {
            throw new IllegalArgumentException("mobile 不是合法的中国大陆手机号");
        }
        return DesensitizedUtil.mobilePhone(mobile);
    }

    /** 身份证脱敏：保留前 3 后 4 */
    public String maskIdCard(String idCard) {
        if (idCard == null || !ID_CARD_SHAPE.matcher(idCard).matches()) {
            throw new IllegalArgumentException("idCard 必须是 15 位或 18 位身份证号");
        }
        return DesensitizedUtil.idCardNum(idCard, 3, 4);
    }

    public boolean isMobile(String value) {
        return Validator.isMobile(value);
    }

    public boolean isEmail(String value) {
        return Validator.isEmail(value);
    }

    /**
     * 按类型校验格式。
     *
     * <p>原实现写的是 {@code "email".equalsIgnoreCase(type) ? isEmail : isMobile}，也就是任何不认识的
     * type 都会静默按手机号处理——拼错成 {@code emial} 也能拿到一个 200 和 false，看不出是自己写错了。
     */
    public boolean validate(String value, String type) {
        return switch (type) {
            case "mobile" -> isMobile(value);
            case "email" -> isEmail(value);
            case "citizen-id" -> Validator.isCitizenId(value);
            default -> throw new IllegalArgumentException(
                    "type 只支持 mobile / email / citizen-id，收到: " + type);
        };
    }

    /** AES/ECB/PKCS5Padding，输出 Hex。相同明文得到相同密文，密钥轮换前请先评估历史数据兼容 */
    public String encrypt(String plain) {
        return aes.encryptHex(plain);
    }

    public String decrypt(String cipherHex) {
        return aes.decryptStr(cipherHex);
    }

    /**
     * 两个日期相差的天数，入参格式 {@value #DATE_PATTERN}。
     *
     * <p>返回绝对值，与 start/end 谁在前无关。
     *
     * <p><b>不要写成 {@code DateUtil.between(..., DateUnit.DAY)}</b>。它算的是毫秒差除以固定
     * 86400000，跨夏令时的两个"整天"只有 23 小时，除法截断后得到 0 天：在美东时区
     * {@code 2026-03-08 → 2026-03-09} 会答 0（正确是 1），{@code 03-07 → 03-09} 答 1（正确是 2）。
     * 天数差是日历概念，必须落在 {@link LocalDate} 上用 {@link ChronoUnit#DAYS}，
     * 它按日历日计数，与时区有没有夏令时无关。
     */
    public long daysBetween(String start, String end) {
        return Math.abs(ChronoUnit.DAYS.between(parseDate(start, "start"), parseDate(end, "end")));
    }

    /**
     * 严格按 {@value #DATE_PATTERN} 解析成日历日。
     *
     * <p>两道关，缺一不可：
     * <ol>
     *   <li><b>先校验形状</b>。带了格式参数的 {@code DateUtil.parse} 只要求开头能匹配，后面的字符
     *   一律忽略，{@code "2026-12-07xyz"}、{@code "2026-12-07 10:30:00"}、{@code " 2026-12-07"}
     *   都会被安静接受；位数也不严格，{@code "2026-1-5"} 同样成立。它们全部返回 200 和一个数字，
     *   调用方看不出自己传错了。</li>
     *   <li><b>再交给 Hutool 判日历是否真实</b>：13 月、2 月 30 日这种形状对、日子不存在的输入，
     *   带格式的 {@code DateUtil.parse} 会抛 {@link DateException}，不带格式的则会把
     *   {@code "2026-13-45"} "修正"成 2027-02-14。{@code DateException} 不是
     *   {@code IllegalArgumentException}，全局 handler 接不住，所以在这里转成参数错误。</li>
     * </ol>
     */
    private LocalDate parseDate(String value, String fieldName) {
        if (value == null || !DATE_SHAPE.matcher(value).matches()) {
            throw new IllegalArgumentException(fieldName + " 必须是 " + DATE_PATTERN + " 格式且真实存在的日期");
        }
        try {
            return DateUtil.parse(value, DATE_PATTERN).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        } catch (DateException e) {
            throw new IllegalArgumentException(fieldName + " 必须是 " + DATE_PATTERN + " 格式且真实存在的日期");
        }
    }

    /** 对外输出前统一做脱敏，得到可直接序列化的对象 */
    public OrderSummary buildSummary(String orderNo, String mobile) {
        return new OrderSummary(orderNo, maskMobile(mobile));
    }

    /**
     * 用 Hutool 的 JSONUtil 序列化同一个对象，用于对比它和 Spring 默认序列化器的输出。
     *
     * <p>注意只有 JavaBean（getter）能被正确序列化；record 的访问器是 {@code name()}，
     * 交给 Hutool 会得到 {@code {}}。
     */
    public String summaryJson(String orderNo, String mobile) {
        return JSONUtil.toJsonStr(buildSummary(orderNo, mobile));
    }
}