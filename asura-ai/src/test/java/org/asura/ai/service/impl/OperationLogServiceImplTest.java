package org.asura.ai.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.ai.entity.OperationLog;
import org.asura.ai.mapper.OperationLogMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 操作日志，不启 Spring。
 *
 * <p>写日志这条路出问题很隐蔽：接口照样返回成功，只是审计记录里少了几行。
 * 所以这里既钉字段是否落全，也钉查询是透传而不是自己拼条件。
 */
class OperationLogServiceImplTest {

    private final OperationLogMapper mapper = mock(OperationLogMapper.class);
    private final OperationLogServiceImpl service = new OperationLogServiceImpl();

    /** LambdaQueryWrapper 翻译 getTimestamp 到列名要靠 MyBatis-Plus 的缓存，纯单测里先预热一次。 */
    @org.junit.jupiter.api.BeforeAll
    static void primeTableInfo() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""),
                OperationLog.class);
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "operationLogMapper", mapper);
    }

    @Test
    @DisplayName("写日志把六个字段和时间都填上，再交给 mapper")
    void logFillsEveryField() {
        service.log("u-1", "rock", "DELETE_DOCUMENT", "document", "d-9", "10.0.0.7");

        var captor = org.mockito.ArgumentCaptor.forClass(OperationLog.class);
        verify(mapper).insert(captor.capture());
        OperationLog saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo("u-1");
        assertThat(saved.getUsername()).isEqualTo("rock");
        assertThat(saved.getOperation()).isEqualTo("DELETE_DOCUMENT");
        assertThat(saved.getTargetType()).isEqualTo("document");
        assertThat(saved.getTargetId()).isEqualTo("d-9");
        assertThat(saved.getIpAddress()).isEqualTo("10.0.0.7");
        assertThat(saved.getTimestamp()).isNotNull();
    }

    @Test
    @DisplayName("按用户查直接透传")
    void logsByUserDelegates() {
        List<OperationLog> hits = List.of(new OperationLog());
        when(mapper.selectByUserId("u-1")).thenReturn(hits);

        assertThat(service.getLogsByUserId("u-1")).isSameAs(hits);
    }

    @Test
    @DisplayName("按操作类型查直接透传")
    void logsByOperationDelegates() {
        List<OperationLog> hits = List.of(new OperationLog());
        when(mapper.selectByOperation("LOGIN")).thenReturn(hits);

        assertThat(service.getLogsByOperation("LOGIN")).isSameAs(hits);
    }

    @Test
    @DisplayName("全量分页先校验分页参数：非法 page/size 直接 400，不下发 SQL")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void allLogsRejectsInvalidPaging() {
        assertThatThrownBy(() -> service.getAllLogs(-1, 20))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("页码不能为负");
        assertThatThrownBy(() -> service.getAllLogs(0, 0))
                .hasMessageContaining("每页数量");
        assertThatThrownBy(() -> service.getAllLogs(0, 201))
                .hasMessageContaining("每页数量");

        org.mockito.Mockito.verify(mapper, org.mockito.Mockito.never())
                .selectPage(any(IPage.class), any(Wrapper.class));
    }

    @Test
    @DisplayName("全量分页：分页参数原样下去，只取当前页记录")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void allLogsPagesAndSortsByTimestampDesc() {
        OperationLog row = new OperationLog();
        row.setId(1L);
        Page<OperationLog> returned = new Page<>(2, 5);
        returned.setRecords(List.of(row));
        returned.setTotal(12);
        when(mapper.selectPage(any(IPage.class), any(Wrapper.class))).thenReturn(returned);

        List<OperationLog> records = service.getAllLogs(2, 5);

        assertThat(records).containsExactly(row);

        var pageCaptor = org.mockito.ArgumentCaptor.forClass(IPage.class);
        var wrapperCaptor = org.mockito.ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).selectPage(pageCaptor.capture(), wrapperCaptor.capture());
        IPage<?> requested = pageCaptor.getValue();
        // 接口 page=2 对应 MyBatis-Plus 的 current=3：Page 从 1 开始，直接传 page 会让第 1 页和第 0 页重复
        assertThat(requested.getCurrent()).isEqualTo(3);
        assertThat(requested.getSize()).isEqualTo(5);
        assertThat(wrapperCaptor.getValue().getSqlSegment()).contains("ORDER BY").contains("timestamp");
    }
}