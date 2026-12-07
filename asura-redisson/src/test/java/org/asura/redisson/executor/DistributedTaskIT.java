package org.asura.redisson.executor;

import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 分布式任务端到端：任务序列化进 Redis，由本实例注册的 worker 执行并回传结果。
 */
@SpringBootTest
class DistributedTaskIT extends AbstractRedisIntegrationTest {

    @Autowired
    private DistributedTaskService taskService;

    @Test
    @DisplayName("提交的任务被执行并返回结果")
    void shouldRunTaskOnWorker() {
        DistributedTaskService.TaskResult result = taskService.submitSum(1, 100, Duration.ofSeconds(20));

        assertThat(result.done()).isTrue();
        assertThat(result.result()).isEqualTo(5050L);
        assertThat(result.taskId()).isNotBlank();
    }
}