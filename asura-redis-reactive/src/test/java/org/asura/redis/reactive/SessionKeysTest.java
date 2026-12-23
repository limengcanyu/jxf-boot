package org.asura.redis.reactive;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.asura.redis.reactive.config.SessionProperties;
import org.junit.jupiter.api.Test;

class SessionKeysTest {

    private final SessionKeys keys = new SessionKeys(new SessionProperties("asura", Duration.ofMinutes(30), 100));

    @Test
    void buildsSessionKey() {
        assertThat(keys.session("u1")).isEqualTo("asura:session:u1");
    }

    @Test
    void sessionPrefixIsStableForStripping() {
        // onlineUserIds 用 keys.session("") 的长度去剥前缀，两者必须一致
        assertThat(keys.session("u1")).startsWith(keys.session(""));
    }

    @Test
    void buildsRankingAndProfileKeys() {
        assertThat(keys.ranking()).isEqualTo("asura:ranking");
        assertThat(keys.profile("u1")).isEqualTo("asura:user:u1");
    }

    @Test
    void trimsUserIdSoOneUserKeepsOneKey() {
        // 不 trim 的话 " u1 " 与 "u1" 是两个 key、两个榜位，列表里还会同时出现两种写法
        assertThat(keys.session(" u1 ")).isEqualTo(keys.session("u1"));
        assertThat(keys.profile("\tu1\n")).isEqualTo(keys.profile("u1"));
        // 剥前缀用的空串前缀不受影响
        assertThat(keys.session("")).isEqualTo("asura:session:");
    }

    @Test
    void patternMatchesSessionKeysOnly() {
        assertThat(keys.sessionPattern()).isEqualTo("asura:session:*");
        assertThat(keys.profile("u1")).doesNotStartWith("asura:session:");
    }
}
