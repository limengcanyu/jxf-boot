package org.asura.ai.service.impl;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 切块逻辑的纯单元测试。切块参数（400 字 / 80 字重叠）是检索质量的地基，
 * 光靠端到端跑一遍看不出边界问题，所以这里直接对着边界打。
 */
class DocumentChunkSplitTest {

    private final DocumentProcessingServiceImpl service = new DocumentProcessingServiceImpl();

    @Test
    void shortTextIsOneChunk() {
        List<String> chunks = service.split("只有一句话。");
        assertThat(chunks).containsExactly("只有一句话。");
    }

    @Test
    void longTextIsSplitWithOverlap() {
        String text = "a".repeat(1000);

        List<String> chunks = service.split(text);

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks.get(0)).hasSize(400);
        // 第二块从 400-80=320 开始，所以和第一块重叠 80 个字符
        assertThat(chunks.get(1)).hasSize(400);
        String rebuilt = chunks.get(0) + chunks.get(1).substring(80);
        assertThat(rebuilt).startsWith("a".repeat(720));
    }

    @Test
    void prefersNewlineAsBreakPoint() {
        String head = "x".repeat(300);
        String text = head + "\n" + "y".repeat(300);

        List<String> chunks = service.split(text);

        // 换行在 300 之后、400 之前，且超过半块，应该切在换行处而不是第 400 个字符
        assertThat(chunks.get(0)).isEqualTo(head);
    }

    @Test
    void doesNotEmitChunkWhenBreakTooEarly() {
        String text = "x\n" + "y".repeat(500);

        List<String> chunks = service.split(text);

        // 换行在第 1 个字符处（小于半块），不能切，否则第一块只有 1 个字
        assertThat(chunks.get(0).length()).isGreaterThan(1);
    }

    @Test
    void trimsSurroundingWhitespace() {
        assertThat(service.split("  \n  内容  \n ")).containsExactly("内容");
    }
}
