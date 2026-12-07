package org.asura.jackson.entity;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * 多态序列化：报文里靠 type 字段区分实现，避免"反序列化成父类型后子字段全丢"。
 *
 * 注意：序列化集合时不能直接 writeValueAsString(list)，那会按运行时类型输出、丢掉 type 字段；
 * 要用 writerFor(new TypeReference&lt;List&lt;Notification&gt;&gt;() {}) 固定声明类型。
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = EmailNotification.class, name = "email"),
        @JsonSubTypes.Type(value = SmsNotification.class, name = "sms")
})
public sealed interface Notification permits EmailNotification, SmsNotification {

    String title();
}
