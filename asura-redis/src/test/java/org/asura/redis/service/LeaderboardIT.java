package org.asura.redis.service;

import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class LeaderboardIT extends AbstractRedisIntegrationTest {

    @Autowired
    private LeaderboardService leaderboardService;

    @Test
    @DisplayName("按分数倒序取前 N 名并带名次")
    void shouldReturnTopNOrderedByScore() {
        String board = "it-" + UUID.randomUUID();

        leaderboardService.increment(board, "alice", 30);
        leaderboardService.increment(board, "bob", 50);
        leaderboardService.increment(board, "carol", 10);
        leaderboardService.increment(board, "bob", 15);

        List<LeaderboardService.RankEntry> top2 = leaderboardService.top(board, 2);

        assertThat(top2).hasSize(2);
        assertThat(top2.get(0).member()).isEqualTo("bob");
        assertThat(top2.get(0).score()).isEqualTo(65D);
        assertThat(top2.get(0).rank()).isEqualTo(1);
        assertThat(top2.get(1).member()).isEqualTo("alice");
        assertThat(leaderboardService.rankOf(board, "carol")).isEqualTo(3);
        assertThat(leaderboardService.rankOf(board, "nobody")).isZero();
    }

    @Test
    @DisplayName("trim 只保留前 N 名，控制内存增长")
    void shouldTrimToKeepSize() {
        String board = "it-" + UUID.randomUUID();
        for (int i = 1; i <= 5; i++) {
            leaderboardService.increment(board, "m" + i, i);
        }

        leaderboardService.trim(board, 3);

        List<LeaderboardService.RankEntry> top = leaderboardService.top(board, 10);
        assertThat(top).hasSize(3);
        assertThat(top).extracting(LeaderboardService.RankEntry::member)
                .containsExactly("m5", "m4", "m3");
    }
}