package org.asura.flaw.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.asura.flaw.dao.entity.ExampleTable;
import org.asura.flaw.dao.mapper.ExampleTableMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 服务实现只是把调用转给 mapper。
 *
 * <p>看起来"没什么可测的"，但这层最容易出的问题恰好是**转错**：把 {@code getListByUserId}
 * 写成 {@code selectList(null)}、或者自己拼 SQL 字符串。断言"参数原样传下去"就是在守预编译。
 */
class ExampleTableServiceImplTest {

    private ExampleTableMapper mapper;
    private ExampleTableServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(ExampleTableMapper.class);
        service = new ExampleTableServiceImpl();
        // ServiceImpl 的 baseMapper 是 protected 字段，单测里直接塞进去
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
    }

    @Test
    @DisplayName("按 userId 查询原样透传，不做二次加工")
    void delegatesToMapper() {
        ExampleTable row = new ExampleTable();
        row.setUserId("u1");
        when(mapper.getListByUserId("u1")).thenReturn(List.of(row));

        List<ExampleTable> result = service.getListByUserId("u1");

        assertThat(result).containsExactly(row);
        verify(mapper).getListByUserId("u1");
    }

    @Test
    @DisplayName("注入串被当作普通参数传下去——证明这条查询走的是 #{} 而不是拼接")
    void injectionPayloadIsJustAParameter() {
        String payload = "1' OR '1'='1";
        when(mapper.getListByUserId(payload)).thenReturn(List.of());

        assertThat(service.getListByUserId(payload)).isEmpty();
        verify(mapper).getListByUserId(payload);
    }

    @Test
    @DisplayName("LIKE 通配符在透传前被转义，用户输入不会变成 SQL 通配符")
    void escapesLikeWildcardsBeforeDelegating() {
        when(mapper.getListByUserId("100\\%")).thenReturn(List.of());

        assertThat(service.getListByUserId("100%")).isEmpty();
        verify(mapper).getListByUserId("100\\%");
    }

    @Test
    @DisplayName("IService 的 list() 也走同一个 mapper，没有被换掉")
    void inheritsBaseMapper() {
        when(mapper.selectList(any())).thenReturn(List.of());

        assertThat(service.list()).isEmpty();
        verify(mapper).selectList(any());
    }
}