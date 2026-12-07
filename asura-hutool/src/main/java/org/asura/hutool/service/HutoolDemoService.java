package org.asura.hutool.service;

import cn.hutool.core.date.DateUnit;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.lang.Snowflake;
import cn.hutool.core.util.DesensitizedUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.lang.Validator;
import cn.hutool.crypto.SecureUtil;
import cn.hutool.crypto.symmetric.AES;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.asura.hutool.domain.OrderSummary;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

/**
 * Hutool 在生产里最常用的几件事：发号、脱敏、校验、对称加密、JSON。
 *
 * 注意 Snowflake 的 workerId/datacenterId 必须全局唯一，单机示例固定 1/1；
 * 多实例部署要从配置或注册中心取值，否则会发出重复 ID。
 */
@Slf4j
@Service
public class HutoolDemoService {

    private final Snowflake snowflake = IdUtil.getSnowflake(1, 1);
    private final AES aes;

    public HutoolDemoService(@Value("${asura.hutool.aes-key}") String aesKey) {
        byte[] key = aesKey.getBytes(StandardCharsets.UTF_8);
        if (key.length != 16 && key.length != 24 && key.length != 32) {
            throw new IllegalStateException("AES 密钥必须是 16/24/32 字节，当前 " + key.length + " 字节");
        }
        this.aes = SecureUtil.aes(key);
    }

    /** 订单号：前缀 + 雪花 ID，可直接落库做主键 */
    public String nextOrderNo() {
        return "SO" + snowflake.nextIdStr();
    }

    /** 手机号脱敏：138****5678 */
    public String maskMobile(String mobile) {
        return DesensitizedUtil.mobilePhone(mobile);
    }

    /** 身份证脱敏：保留前 3 后 4 */
    public String maskIdCard(String idCard) {
        return DesensitizedUtil.idCardNum(idCard, 3, 4);
    }

    public boolean isMobile(String value) {
        return Validator.isMobile(value);
    }

    public boolean isEmail(String value) {
        return Validator.isEmail(value);
    }

    /** AES/ECB/PKCS5Padding，输出 Hex。密钥轮换前请先评估历史数据兼容 */
    public String encrypt(String plain) {
        return aes.encryptHex(plain);
    }

    public String decrypt(String cipherHex) {
        return aes.decryptStr(cipherHex);
    }

    /** 两个日期相差的天数，入参格式 yyyy-MM-dd */
    public long daysBetween(String start, String end) {
        return DateUtil.between(DateUtil.parse(start), DateUtil.parse(end), DateUnit.DAY);
    }

    /** 对外输出前统一做脱敏 + JSON 化 */
    public String summaryJson(String orderNo, String mobile) {
        OrderSummary summary = new OrderSummary(orderNo, maskMobile(mobile));
        return JSONUtil.toJsonStr(summary);
    }
}
