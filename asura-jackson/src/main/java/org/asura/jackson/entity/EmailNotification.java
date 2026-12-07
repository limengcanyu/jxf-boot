package org.asura.jackson.entity;

public record EmailNotification(String title, String to, String subject) implements Notification {
}
