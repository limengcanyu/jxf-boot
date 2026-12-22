package org.asura.ai.mapper;

import org.asura.ai.entity.Document;
import org.asura.ai.entity.DocumentCategory;
import org.asura.ai.entity.OperationLog;
import org.asura.ai.entity.User;
import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 三份 mapper XML 在真实 MySQL 上的执行结果。
 *
 * <p>为什么非要有这一层：这几个 XML 里写的是 MySQL 方言（{@code LIMIT #{offset}, #{size}}、
 * {@code CONCAT('%', #{keyword}, '%')}、{@code ORDER BY timestamp}），而过去跑在内存 HSQLDB 上。
 * 换真库后有几类问题只有在 MySQL 才会露头：CLOB 类型不存在、{@code operation_log} 表漏建、
 * 文本列大小写与排序规则不同导致 {@code LIKE} 结果不一致。这些都不是 mock 单测能发现的。</p>
 *
 * <p>每个用例自造数据 + 唯一前缀，避免和种子数据、其它用例互相踩（整个库被同一轮所有 IT 共用）。</p>
 */
@SpringBootTest
class DocumentMapperIT extends AbstractMySQLIntegrationTest {

    @Autowired
    private DocumentMapper documentMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private OperationLogMapper operationLogMapper;

    @Autowired
    private DocumentCategoryMapper documentCategoryMapper;

    private String keyword;

    /** 本用例专属分类：selectByPage / countByCategory 靠它隔离，别去赌全表排序。 */
    private String categoryId;

    @BeforeEach
    void setUp() {
        keyword = "kw" + UUID.randomUUID().toString().substring(0, 8);
        categoryId = "cat-" + keyword;
        DocumentCategory category = new DocumentCategory();
        category.setId(categoryId);
        category.setName("分类 " + keyword);
        category.setSortOrder(0);
        documentCategoryMapper.insert(category);

        for (int i = 1; i <= 3; i++) {
            Document doc = new Document();
            doc.setId("doc-" + keyword + "-" + i);
            doc.setCategoryId(categoryId);
            doc.setFilename("file-" + i + ".txt");
            doc.setOriginalFilename(keyword + "-" + i + ".txt");
            doc.setTitle("文档 " + i);
            doc.setFileType("text/plain");
            doc.setFileSize(1024L * i);
            doc.setContent("正文内容 " + i + " " + keyword);
            doc.setCreatedAt(LocalDateTime.now().minusDays(i));
            documentMapper.insert(doc);
        }
    }

    @Test
    @DisplayName("searchByKeyword：内容与文件名都能命中，且只返回本用例的数据")
    void searchByKeywordMatchesContentAndFilename() {
        List<Document> byContent = documentMapper.searchByKeyword("正文内容");
        assertThat(byContent).extracting(Document::getId).anyMatch(id -> id.startsWith("doc-" + keyword));

        // 文件名里的前缀同样能命中（OR 的第二个分支）
        List<Document> byFilename = documentMapper.searchByKeyword(keyword + "-2.txt");
        assertThat(byFilename).hasSize(1);
        assertThat(byFilename.get(0).getId()).isEqualTo("doc-" + keyword + "-2");

        assertThat(documentMapper.countByKeyword(keyword)).isEqualTo(3L);
    }

    @Test
    @DisplayName("selectByPage：LIMIT offset,size 在 MySQL 上按 created_at 倒序切页")
    void selectByPagePaginates() {
        Map<String, Object> params = new HashMap<>();
        params.put("offset", 0);
        params.put("size", 2);
        params.put("categoryId", categoryId);

        List<Document> firstPage = documentMapper.selectByPage(params);
        assertThat(firstPage).hasSize(2);
        // ORDER BY created_at DESC：刚插的三条里 i=1 最新（createdAt 减 1 天）
        assertThat(firstPage.get(0).getId()).isEqualTo("doc-" + keyword + "-1");

        params.put("size", 3);
        List<Document> all = documentMapper.selectByPage(params);
        assertThat(all).hasSizeLessThanOrEqualTo(3);
        // 分页必须稳定：同一参数连查两次顺序一致
        assertThat(documentMapper.selectByPage(params)).extracting(Document::getId)
                .containsExactlyElementsOf(all.stream().map(Document::getId).toList());
    }

    @Test
    @DisplayName("selectByPage / searchByKeyword 都把 title、author 带回来，不能是 null")
    void pagedQueriesReturnTitleAndAuthor() {
        // 建数据时 title 写了、author 没写，这里补一条带 author 的
        Document withAuthor = new Document();
        withAuthor.setId("doc-" + keyword + "-a");
        withAuthor.setCategoryId(categoryId);
        withAuthor.setFilename("a.txt");
        withAuthor.setOriginalFilename(keyword + "-a.txt");
        withAuthor.setTitle("带作者 " + keyword);
        withAuthor.setAuthor("赵强");
        withAuthor.setFileType("text/plain");
        withAuthor.setFileSize(2048L);
        withAuthor.setContent("作者正文 " + keyword);
        withAuthor.setCreatedAt(LocalDateTime.now().plusMinutes(1));
        documentMapper.insert(withAuthor);

        Map<String, Object> params = new HashMap<>();
        params.put("offset", 0);
        params.put("size", 10);
        params.put("categoryId", categoryId);

        // 改前 XML 的 resultMap 与 SELECT 都没有 title/author：库里明明有值，
        // 这一页回来全是 null，而 /all（MyBatis-Plus selectList）却带着值，同一个库两种形状
        Document paged = documentMapper.selectByPage(params).stream()
                .filter(d -> d.getId().equals("doc-" + keyword + "-1")).findFirst().orElseThrow();
        assertThat(paged.getTitle()).isEqualTo("文档 1");

        Document searched = documentMapper.searchByKeyword(keyword + "-a.txt").get(0);
        assertThat(searched.getTitle()).isEqualTo("带作者 " + keyword);
        assertThat(searched.getAuthor()).isEqualTo("赵强");
    }

    @Test
    @DisplayName("countByCategory：按分类精确计数，不存在的分类为 0")
    void countByCategoryHandlesNullAndSpecific() {
        assertThat(documentMapper.countByCategory(categoryId)).isEqualTo(3L);
        assertThat(documentMapper.countByCategory("no-such-category-" + keyword)).isZero();

        // categoryId 传 null 时 COUNT 不带条件：至少包含本用例这 3 条
        assertThat(documentMapper.countByCategory(null)).isGreaterThanOrEqualTo(3L);
    }

    @Test
    @DisplayName("UserMapper：按用户名/邮箱查，enum 角色能读回")
    void userMapperReadsByUsernameAndEmail() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = new User();
        user.setId(UUID.randomUUID().toString());
        user.setUsername("u" + suffix);
        user.setPassword("$2a$10$hash");
        user.setEmail("u" + suffix + "@example.com");
        user.setRole(org.asura.ai.entity.Role.USER);
        userMapper.insert(user);

        assertThat(userMapper.selectByUsername("u" + suffix))
                .isNotNull()
                .satisfies(u -> {
                    assertThat(u.getEmail()).isEqualTo("u" + suffix + "@example.com");
                    assertThat(u.getRole()).isEqualTo(org.asura.ai.entity.Role.USER);
                });
        assertThat(userMapper.selectByEmail("u" + suffix + "@example.com")).isNotNull();
        assertThat(userMapper.selectByUsername("nobody-" + suffix)).isNull();
    }

    @Test
    @DisplayName("OperationLogMapper：operation_log 表存在且 timestamp 列可用（这张表原先漏建）")
    void operationLogQueriesWork() {
        String userId = UUID.randomUUID().toString();
        OperationLog log = new OperationLog();
        log.setUserId(userId);
        log.setUsername("tester");
        log.setOperation("LOGIN");
        log.setTargetType("USER");
        log.setTargetId(userId);
        log.setIpAddress("127.0.0.1");
        log.setTimestamp(LocalDateTime.now());
        operationLogMapper.insert(log);

        assertThat(operationLogMapper.selectByUserId(userId))
                .hasSize(1)
                .allSatisfy(l -> assertThat(l.getOperation()).isEqualTo("LOGIN"));
        assertThat(operationLogMapper.selectByOperation("LOGIN")).isNotEmpty();
    }
}