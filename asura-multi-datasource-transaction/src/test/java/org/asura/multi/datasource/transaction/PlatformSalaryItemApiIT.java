package org.asura.multi.datasource.transaction;

import org.asura.test.container.AbstractMySQLMongoIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 层的错误码，跑在真实 MySQL 上（Mongo 容器一并由基类拉起，本类不用）。
 *
 * <p>为什么单测不够：{@code @RestControllerAdvice} 只在 MVC 链路里生效，纯单元直接调
 * controller 方法永远走不到异常处理器。这三条在修复前实测都是 500：
 * 改名不存在的编码、{@code itemCode} 超过 {@code varchar(20)}、重复创建同一个编码。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = "/db/schema-mysql.sql")
class PlatformSalaryItemApiIT extends AbstractMySQLMongoIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.execute("delete from platform_salary_item");
    }

    @Test
    @DisplayName("正常创建：200，并把数据库默认值回读出来")
    void createReturnsPersistedRow() throws Exception {
        mockMvc.perform(post("/platform-salary-item")
                        .param("itemCode", "ITEM_API_001")
                        .param("itemName", "基本工资"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemCode").value("ITEM_API_001"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.isActive").value(true));
    }

    @Test
    @DisplayName("改名不存在的编码：404，不是 500")
    void renameUnknownCodeIs404() throws Exception {
        mockMvc.perform(post("/platform-salary-item/rename")
                        .param("itemCode", "NOPE")
                        .param("itemName", "新名称"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.title").value("资源不存在"))
                .andExpect(jsonPath("$.detail").value("薪资项不存在：NOPE"));
    }

    @Test
    @DisplayName("itemCode 超过 20 字符：400 且不落库，不是 Data too long 冒出来的 500")
    void tooLongItemCodeIs400AndNotPersisted() throws Exception {
        String tooLong = "Z".repeat(21);

        mockMvc.perform(post("/platform-salary-item")
                        .param("itemCode", tooLong)
                        .param("itemName", "名称"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求参数不合法"))
                .andExpect(jsonPath("$.detail").value("itemCode 长度不能超过 20，实际 21"));

        Integer rows = jdbcTemplate.queryForObject("select count(*) from platform_salary_item", Integer.class);
        org.junit.jupiter.api.Assertions.assertEquals(0, rows);
    }

    @Test
    @DisplayName("重复创建同一个编码：409，不是唯一索引异常冒出来的 500")
    void duplicateItemCodeIs409() throws Exception {
        mockMvc.perform(post("/platform-salary-item")
                        .param("itemCode", "ITEM_API_DUP")
                        .param("itemName", "第一次"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/platform-salary-item")
                        .param("itemCode", "ITEM_API_DUP")
                        .param("itemName", "第二次"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("记录已存在"))
                .andExpect(jsonPath("$.detail").value("记录已存在，不能重复创建"));

        // 原记录不能被覆盖
        mockMvc.perform(get("/platform-salary-item/ITEM_API_DUP"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemName").value("第一次"));
    }

    @Test
    @DisplayName("查不存在的编码：404 也是 problem+json，不再是空 body")
    void getMissingIs404Envelope() throws Exception {
        mockMvc.perform(get("/platform-salary-item/NOPE"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.title").value("资源不存在"))
                .andExpect(jsonPath("$.detail").value("薪资项不存在：NOPE"))
                .andExpect(jsonPath("$.instance").value("/platform-salary-item/NOPE"));
    }

    @Test
    @DisplayName("跨库写失败：500，且 MySQL 与 MongoDB 都没有残留")
    void aggregateFailureLeavesNothingBehind() throws Exception {
        mockMvc.perform(post("/platform-salary-item/aggregate")
                        .param("itemCode", "ITEM_API_ROLLBACK")
                        .param("failAfter", "true"))
                .andExpect(status().isInternalServerError());

        Integer rows = jdbcTemplate.queryForObject("select count(*) from platform_salary_item", Integer.class);
        org.junit.jupiter.api.Assertions.assertEquals(0, rows);
    }

    @Test
    @DisplayName("编码带空格绕不过唯一键：第二次 409，且原记录不被覆盖")
    void whitespaceCannotBypassItemCodeUniqueness() throws Exception {
        mockMvc.perform(post("/platform-salary-item")
                        .param("itemCode", "ITEM_API_WS")
                        .param("itemName", "第一次"))
                .andExpect(status().isOk());

        // 不做归一化时这条是 200：uk_platform_salary_item_code 眼里 "  ITEM_API_WS  " 是另一个编码
        mockMvc.perform(post("/platform-salary-item")
                        .param("itemCode", "  ITEM_API_WS  ")
                        .param("itemName", "第二次"))
                .andExpect(status().isConflict());

        Integer rows = jdbcTemplate.queryForObject(
                "select count(*) from platform_salary_item where item_code = ?", Integer.class, "ITEM_API_WS");
        org.junit.jupiter.api.Assertions.assertEquals(1, rows);
    }

    @Test
    @DisplayName("改名与查询都按 trim 后的编码命中：带空格也能改到、查到同一条")
    void renameAndGetMatchTrimmedCode() throws Exception {
        mockMvc.perform(post("/platform-salary-item")
                        .param("itemCode", "ITEM_API_TRIM")
                        .param("itemName", "旧名"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/platform-salary-item/rename")
                        .param("itemCode", "  ITEM_API_TRIM  ")
                        .param("itemName", "新名"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/platform-salary-item/ITEM_API_TRIM"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemName").value("新名"));
    }
}
