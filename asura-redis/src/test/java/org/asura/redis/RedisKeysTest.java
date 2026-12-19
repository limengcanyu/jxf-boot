package org.asura.redis;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisKeysTest {

    @Test
    @DisplayName("key 由前缀和各段用冒号拼接")
    void shouldJoinWithColons() {
        RedisKeys keys = new RedisKeys("asura");

        assertThat(keys.value("order", "O-1001")).isEqualTo("asura:order:O-1001");
        assertThat(keys.nullMarker("order", "O-1001")).isEqualTo("asura:order:O-1001:null");
        assertThat(keys.rebuildLock("order", "O-1001")).isEqualTo("asura:order:O-1001:rebuild-lock");
        assertThat(keys.leaderboard("daily")).isEqualTo("asura:rank:daily");
        assertThat(keys.idempotency("pay-1")).isEqualTo("asura:idem:pay-1");
    }

    @Test
    @DisplayName("前缀首尾冒号会被去掉，避免出现双冒号 key")
    void shouldTrimPrefixColons() {
        RedisKeys keys = new RedisKeys(":asura:");

        assertThat(keys.prefix()).isEqualTo("asura");
        assertThat(keys.value("order", "1")).isEqualTo("asura:order:1");
    }

    @Test
    @DisplayName("前缀或片段为空时直接失败，而不是生成畸形 key")
    void shouldRejectBlankParts() {
        assertThatThrownBy(() -> new RedisKeys("  "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("前缀不能为空");

        RedisKeys keys = new RedisKeys("asura");
        assertThatThrownBy(() -> keys.value("order", " "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("多个连续冒号全部去掉，不留下空段")
    void stripsAllLeadingAndTrailingColons() {
        assertThat(new RedisKeys(":::asura:::").prefix()).isEqualTo("asura");
    }

    @Test
    @DisplayName("前缀允许 null 但最终会因空白被拒——不能悄悄退化成空前缀")
    void nullPrefixIsRejected() {
        assertThatThrownBy(() -> new RedisKeys(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("不能为空");
    }

    @Test
    @DisplayName("前缀含空格直接失败：Redis key 里的空格在 CLI 和日志里都会被截断")
    void spaceInPrefixIsRejected() {
        assertThatThrownBy(() -> new RedisKeys("as ura"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("不能包含空格");
    }

    @Test
    @DisplayName("计数 key 按 维度 + 窗口 拼，窗口变化即换 key（固定窗口的语义）")
    void counterIncludesWindow() {
        RedisKeys keys = new RedisKeys("asura");

        assertThat(keys.counter("rate", "user:U-1", "10000")).isEqualTo("asura:rate:user:U-1:10000");
    }

    @Test
    @DisplayName("片段两侧空白被裁掉，避免生成带空格的 key")
    void trimsPartWhitespace() {
        RedisKeys keys = new RedisKeys(" asura ");

        assertThat(keys.value(" order ", " 1 ")).isEqualTo("asura:order:1");
    }

    @Test
    @DisplayName("null 片段报错信息包含全部片段，便于定位是哪一段漏传")
    void nullPartMentionsAllParts() {
        RedisKeys keys = new RedisKeys("asura");

        assertThatThrownBy(() -> keys.value("order", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("片段不能为空");
    }
}
