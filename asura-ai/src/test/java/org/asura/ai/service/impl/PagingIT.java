package org.asura.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.ai.dto.PageResponse;
import org.asura.ai.entity.Document;
import org.asura.ai.entity.DocumentCategory;
import org.asura.ai.entity.OperationLog;
import org.asura.ai.entity.Role;
import org.asura.ai.entity.User;
import org.asura.ai.mapper.DocumentCategoryMapper;
import org.asura.ai.mapper.DocumentMapper;
import org.asura.ai.mapper.UserMapper;
import org.asura.ai.service.DocumentService;
import org.asura.ai.service.OperationLogService;
import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 分页在真实 MySQL 上的行为。
 *
 * <p>为什么非要连库：{@code PaginationInnerInterceptor} 是不是真的装上了、SQL 里有没有拼
 * {@code LIMIT}、{@code offset} 传的是 long 会不会被 MySQL 拒，这些全靠真库才看得见。
 * 单测里 mapper 是 mock 的，插件装没装都一样"通过"——这正是当初 {@code AdminController}
 * 声明了 page/size 却一直返回全表、没人发现的原因。
 */
@SpringBootTest
class PagingIT extends AbstractMySQLIntegrationTest {

    @Autowired
    private DocumentService documentService;

    @Autowired
    private DocumentMapper documentMapper;

    @Autowired
    private DocumentCategoryMapper categoryMapper;

    @Autowired
    private OperationLogService operationLogService;

    @Autowired
    private UserMapper userMapper;

    private String categoryId;
    private String marker;

    @BeforeEach
    void setUp() {
        marker = "it-" + UUID.randomUUID();
        categoryId = UUID.randomUUID().toString();

        DocumentCategory category = new DocumentCategory();
        category.setId(categoryId);
        category.setName(marker);
        category.setSortOrder(1);
        category.setCreatedAt(LocalDateTime.now());
        category.setUpdatedAt(LocalDateTime.now());
        categoryMapper.insert(category);

        for (int i = 0; i < 3; i++) {
            Document document = new Document();
            document.setId(UUID.randomUUID().toString());
            document.setFilename(marker + "-" + i + ".txt");
            document.setOriginalFilename(marker + "-" + i + ".txt");
            document.setFileType("text/plain");
            document.setFileSize(10L);
            document.setCategoryId(categoryId);
            document.setCreatedAt(LocalDateTime.now());
            document.setUpdatedAt(LocalDateTime.now());
            documentMapper.insert(document);
        }
    }

    @Test
    @DisplayName("文档分页：LIMIT 真的生效，total 来自单独的 count 语句")
    void documentPagingHitsTheDatabase() {
        PageResponse<Document> first = documentService.getDocuments(0, 2, categoryId);

        assertThat(first.getContent()).hasSize(2);
        assertThat(first.getTotalElements()).isEqualTo(3);
        assertThat(first.getTotalPages()).isEqualTo(2);

        PageResponse<Document> second = documentService.getDocuments(1, 2, categoryId);
        assertThat(second.getContent()).hasSize(1);
        assertThat(second.getContent().get(0).getId())
                .as("第二页不能是第二页和第一页重复")
                .isNotIn(first.getContent().stream().map(Document::getId).toList());

        assertThat(documentService.getDocuments(9, 2, categoryId).getContent()).isEmpty();
    }

    @Test
    @DisplayName("分页插件真的装上了：Page.total 不再是 0，records 被 LIMIT 住")
    void paginationInterceptorIsRegistered() {
        for (int i = 0; i < 5; i++) {
            User user = new User();
            user.setId(UUID.randomUUID().toString());
            user.setUsername(marker + "-u" + i);
            user.setPassword("x");
            user.setEmail(marker + "-" + i + "@example.com");
            user.setRole(Role.USER);
            user.setCreatedAt(LocalDateTime.now());
            user.setUpdatedAt(LocalDateTime.now());
            userMapper.insert(user);
        }

        Page<User> page = userMapper.selectPage(new Page<>(1, 2),
                new LambdaQueryWrapper<User>().gt(User::getUsername, marker).lt(User::getUsername, marker + "-z"));

        assertThat(page.getRecords()).as("没有分页插件时这里会返回全部 5 条").hasSize(2);
        assertThat(page.getTotal()).as("没有分页插件时 total 恒为 0").isEqualTo(5);
    }

    @Test
    @DisplayName("日志列表按每页数量截断（page 从 0 开始换算成 current=1）")
    void operationLogsAreLimited() {
        for (int i = 0; i < 25; i++) {
            // user_id 是 VARCHAR(36)，正好是一个 UUID 的长度；拿带前缀的 marker 当 userId 会超长
            operationLogService.log(UUID.randomUUID().toString(), "tester", marker, "doc", "t-" + i, "127.0.0.1");
        }

        List<OperationLog> firstPage = operationLogService.getAllLogs(0, 10);

        assertThat(firstPage).as("没有分页插件时这里会是 25 条").hasSize(10);
    }
}