package org.asura.jackson.dto;

public record SmsNotification(String title, String phone, int retryTimes) implements Notification {
}
