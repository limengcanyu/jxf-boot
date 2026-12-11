package org.asura.jackson.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Date;
import java.util.List;

/**
 * 接口返回的固定样例数据。
 *
 * <p>写死在代码里而不是随机生成：本模块要演示"同一份数据被两条序列化链路处理后的差异"，
 * 数据固定了，两次 curl 的输出才能逐字符对比。
 */
public final class SampleData {

    /** 北京时间 2026-12-07 10:30:00 */
    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-07T02:30:00Z");

    private SampleData() {
    }

    public static Person person() {
        return new Person("rock",
                Date.from(FIXED_INSTANT),
                LocalDateTime.of(2026, 12, 7, 10, 30, 0),
                LocalDate.of(2026, 12, 7),
                LocalTime.of(10, 30, 0));
    }

    public static List<Notification> notifications() {
        return List.of(
                new EmailNotification("订单已发货", "a@b.com", "发货通知"),
                new SmsNotification("验证码", "13800000000", 2));
    }
}
