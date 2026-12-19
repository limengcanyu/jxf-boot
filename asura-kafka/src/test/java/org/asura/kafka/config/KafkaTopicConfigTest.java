package org.asura.kafka.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * topic 兜底声明：名字、分区数、副本数都要能对上。
 *
 * <p>分区数写错不会报错，只会让"同一订单有序"悄悄失效——分区一变，同一个 key 落到哪个分区
 * 就取决于分区数取模，扩容或改配置都会打乱。这里把三个 topic 的期望值都钉住。</p>
 */
class KafkaTopicConfigTest {

    private final KafkaTopicConfig config = new KafkaTopicConfig();

    @Test
    @DisplayName("订单事件 topic：3 分区、1 副本")
    void orderEventsTopicHasThreePartitions() {
        NewTopic topic = config.orderEvents();

        assertThat(topic.name()).isEqualTo(KafkaTopic.ORDER_EVENTS);
        assertThat(topic.numPartitions()).isEqualTo(3);
        assertThat(topic.replicationFactor()).isEqualTo((short) 1);
    }

    @Test
    @DisplayName("死信 topic：只有 1 分区，名字必须与被转投的默认后缀一致")
    void deadLetterTopicHasSinglePartition() {
        NewTopic topic = config.orderEventsDeadLetter();

        assertThat(topic.name()).isEqualTo(KafkaTopic.ORDER_EVENTS_DLT);
        assertThat(topic.numPartitions()).isEqualTo(1);
        // 死信名必须是"原 topic 名 + -dlt"，否则消息会被写到没人监听的 topic 上
        assertThat(topic.name()).isEqualTo(KafkaTopic.ORDER_EVENTS + "-dlt");
    }

    @Test
    @DisplayName("Streams 聚合结果 topic：1 分区")
    void statsTopicHasSinglePartition() {
        NewTopic topic = config.orderStats();

        assertThat(topic.name()).isEqualTo(KafkaTopic.ORDER_STATS);
        assertThat(topic.numPartitions()).isEqualTo(1);
        assertThat(topic.replicationFactor()).isEqualTo((short) 1);
    }
}