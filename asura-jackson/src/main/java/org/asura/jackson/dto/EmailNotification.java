package org.asura.jackson.dto;

public record EmailNotification(String title, String to, String subject) implements Notification {
}
