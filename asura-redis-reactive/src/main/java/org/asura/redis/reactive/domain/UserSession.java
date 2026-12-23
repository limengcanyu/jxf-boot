package org.asura.redis.reactive.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 登录会话，落在 Redis 的 Hash 结构里。
 *
 * <p>会话是典型的"字段少、整读整写、需要单独过期"的数据，用 Hash 比用一个大 JSON 字符串好：
 * 想单独取出 {@code loginAt} 不用把整个对象反序列化，单字段过期也做不到（Hash 只能整体过期）。</p>
 *
 * @param userId           用户编号
 * @param username         用户名
 * @param ip               登录 IP
 * @param loginAtEpochMilli 登录时间
 */
public record UserSession(String userId, String username, String ip, long loginAtEpochMilli) {

    public UserSession {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("用户编号不能为空");
        }
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("用户名不能为空");
        }
        if (ip == null || ip.isBlank()) {
            throw new IllegalArgumentException("登录 IP 不能为空");
        }
        if (loginAtEpochMilli <= 0) {
            throw new IllegalArgumentException("登录时间必须是正数毫秒戳，实际 " + loginAtEpochMilli);
        }
    }

    /** 转成 Hash 的 field → value。值类型决定 JSON 序列化后的形态。 */
    public Map<String, Object> toHash() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("username", username);
        fields.put("ip", ip);
        fields.put("loginAt", loginAtEpochMilli);
        return fields;
    }

    /**
     * 从 Hash 还原。
     *
     * <p>注意要按 {@link Number} 取时间：JSON 反序列化回来的整数可能是 {@code Integer} 也可能是 {@code Long}，
     * 直接强转 {@code (Long)} 在小数值上会 {@code ClassCastException}。</p>
     */
    public static UserSession fromHash(String userId, Map<Object, Object> fields) {
        Object loginAt = fields.get("loginAt");
        if (loginAt == null) {
            throw new IllegalStateException("会话缺少 loginAt 字段: " + userId);
        }
        // 值不是 JSON 数字时（redis-cli 写成 "123"、别的语言把毫秒戳当字符串）不能直接强转：
        // ((Number) x) 抛的是 ClassCastException，它不在"数据读不出来"的白名单里，
        // 于是同一个 key 的 GET /sessions/{id} 是 500、/sessions/{id}/raw 却是 200，
        // 而且 corruptSessionReads 一动不动——脏读监控上看不出任何异常。
        // 翻成 IllegalStateException 才能和"缺字段"一样走 404 自愈。
        if (!(loginAt instanceof Number millis)) {
            throw new IllegalStateException("会话的 loginAt 不是数字: " + userId
                    + "，实际类型 " + loginAt.getClass().getSimpleName());
        }
        // username/ip 不能走 String.valueOf(null)：那会得到字符串 "null"，一路通过非空校验，
        // 最终把"字段丢了"显示成用户名 "null"，比直接报错难查得多
        return new UserSession(userId,
                requiredText(fields, "username", userId),
                requiredText(fields, "ip", userId),
                millis.longValue());
    }

    private static String requiredText(Map<Object, Object> fields, String field, String userId) {
        Object value = fields.get(field);
        if (value == null) {
            throw new IllegalStateException("会话缺少 " + field + " 字段: " + userId);
        }
        return String.valueOf(value);
    }
}
