package org.asura.redis.reactive.web.dto;

import org.asura.redis.reactive.domain.UserProfile;

public record ProfileResponse(String userId, String username, String email, String department) {

    public static ProfileResponse of(UserProfile profile) {
        return new ProfileResponse(profile.userId(), profile.username(), profile.email(), profile.department());
    }
}
