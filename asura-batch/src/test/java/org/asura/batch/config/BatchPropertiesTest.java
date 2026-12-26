package org.asura.batch.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 配置绑定期就该拒绝的值。
 *
 * <p>这些不是"防御性编程"：{@code chunk-size=0} 会让上下文启动阶段抛异常，报错点离配置文件很远；
 * {@code generate-count} 为负会安静地生成空文件，下游把 0 当成正常结果。
 */
class BatchPropertiesTest {

    private static final String WORK_DIR = "target/batch-work";

    private static final String INPUT = "classpath:sample-data.csv";

    @Test
    void acceptsTheDefaults() {
        BatchProperties properties = new BatchProperties(WORK_DIR, INPUT, 3, 5, 10);

        assertThat(properties.chunkSize()).isEqualTo(3);
        assertThat(properties.skipLimit()).isEqualTo(5);
        assertThat(properties.generateCount()).isEqualTo(10);
    }

    @Test
    void rejectsBlankWorkDirAndInputFile() {
        assertThatThrownBy(() -> new BatchProperties(" ", INPUT, 3, 5, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("work-dir");
        assertThatThrownBy(() -> new BatchProperties(null, INPUT, 3, 5, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("work-dir");
        assertThatThrownBy(() -> new BatchProperties(WORK_DIR, " ", 3, 5, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("input-file");
        assertThatThrownBy(() -> new BatchProperties(WORK_DIR, null, 3, 5, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("input-file");
    }

    @Test
    void rejectsChunkSizeBelowOne() {
        assertThatThrownBy(() -> new BatchProperties(WORK_DIR, INPUT, 0, 5, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("chunk-size");
        assertThatThrownBy(() -> new BatchProperties(WORK_DIR, INPUT, -1, 5, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("chunk-size");
    }

    @Test
    void rejectsNegativeSkipLimitAndGenerateCount() {
        assertThatThrownBy(() -> new BatchProperties(WORK_DIR, INPUT, 3, -1, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("skip-limit");
        assertThatThrownBy(() -> new BatchProperties(WORK_DIR, INPUT, 3, 5, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("generate-count");
    }

    @Test
    @DisplayName("三个数值的下界是闭区间：1 / 0 / 0 都能用")
    void acceptsTheLowerBounds() {
        // 只测"越界被拒"挡不住把边界写成 < 1 改成 <= 1：那样 chunk-size=1 也会被拒，
        // 而它是最常见的"一次一条"调试配置
        BatchProperties properties = new BatchProperties(WORK_DIR, INPUT, 1, 0, 0);

        assertThat(properties.chunkSize()).isEqualTo(1);
        assertThat(properties.skipLimit()).isZero();
        assertThat(properties.generateCount()).isZero();
    }
}