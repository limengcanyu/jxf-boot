package org.asura.jackson.entity;

public record SmsNotification(String title, String phone, int retryTimes) implements Notification {
}
