package org.asura.redis.reactive.web.dto;

import org.asura.redis.reactive.domain.UserSession;

public record SessionResponse(String userId, String username, String ip, long loginAtEpochMilli) {

    public static SessionResponse of(UserSession session) {
        return new SessionResponse(session.userId(), session.username(), session.ip(),
                session.loginAtEpochMilli());
    }
}
