package org.asura.mybatis.plus.audit;

import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.mapping.SqlSource;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.session.Configuration;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.AddressMapper;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.AuditLogMapper;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.UserMapper;
import org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 审计拦截器。
 * <p>
 * 这里用真实的 {@link MappedStatement}（不是 mock）：拦截器的判断条件就是
 * "语句 id 前缀 + 命令类型"，用假对象测等于把自己的实现假设再抄一遍。
 * <p>
 * 递归保护单列一条：拦截器在自己写审计日志时会被再次触发，没有 ThreadLocal 标记
 * 就是无限递归——线上表现是 StackOverflowError，不是"多记一条日志"。
 */
class AuditLogInterceptorTest {

    private static final Configuration CONFIGURATION = new Configuration();

    private final AuditLogMapper auditLogMapper = mock(AuditLogMapper.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<AuditLogMapper> provider = mock(ObjectProvider.class);

    private final AuditLogInterceptor interceptor = new AuditLogInterceptor(provider);

    @AfterEach
    void tearDown() {
        OperatorContext.clear();
    }

    @Test
    void nonUserStatementsAreNotAudited() throws Throwable {
        MappedStatement statement = statement(AddressMapper.class.getName() + ".insert",
                "INSERT INTO t_address (receiver) VALUES (?)", SqlCommandType.INSERT);
        Invocation invocation = invocation(statement, "param");

        assertThat(interceptor.intercept(invocation)).isEqualTo("ok");
        verifyNoInteractions(auditLogMapper);
        verify(provider, never()).getObject();
    }

    @Test
    void userSelectsAreNotAudited() throws Throwable {
        MappedStatement statement = statement(UserMapper.class.getName() + ".selectById",
                "SELECT * FROM t_user WHERE id = ?", SqlCommandType.SELECT);

        assertThat(interceptor.intercept(invocation(statement, 1L))).isEqualTo("ok");
        verifyNoInteractions(auditLogMapper);
        // 只看 auditLogMapper 不够：SELECT 被误判成"要审计"时，record() 会先碰 provider 再在
        // getBoundSql/insert 上抛异常被吞掉，auditLogMapper 仍然一次都没被调用
        verify(provider, never()).getObject();
    }

    @Test
    void userInsertIsAuditedWithOperatorAndNormalizedSql() throws Throwable {
        when(provider.getObject()).thenReturn(auditLogMapper);
        OperatorContext.set(new Operator("ops-1", "运维小张"));
        MappedStatement statement = statement(UserMapper.class.getName() + ".insert",
                "INSERT   INTO\n        t_user (username)\n        VALUES (?)", SqlCommandType.INSERT);

        assertThat(interceptor.intercept(invocation(statement, "alice"))).isEqualTo("ok");

        ArgumentCaptor<org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity> captor =
                ArgumentCaptor.forClass(org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity.class);
        verify(auditLogMapper).insert(captor.capture());
        var entity = captor.getValue();
        assertThat(entity.getOperatorId()).isEqualTo("ops-1");
        assertThat(entity.getOperatorName()).isEqualTo("运维小张");
        assertThat(entity.getTableName()).isEqualTo("t_user");
        assertThat(entity.getCommandType()).isEqualTo("INSERT");
        assertThat(entity.getSqlText()).isEqualTo("INSERT INTO t_user (username) VALUES (?)");
        assertThat(entity.getOccurredAt()).isNotNull();
    }

    @Test
    void auditStillWorksWithoutOperator() throws Throwable {
        when(provider.getObject()).thenReturn(auditLogMapper);
        MappedStatement statement = statement(UserMapper.class.getName() + ".deleteById",
                "UPDATE t_user SET deleted = 1 WHERE id = ?", SqlCommandType.UPDATE);

        interceptor.intercept(invocation(statement, 1L));

        ArgumentCaptor<org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity> captor =
                ArgumentCaptor.forClass(org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity.class);
        verify(auditLogMapper).insert(captor.capture());
        assertThat(captor.getValue().getOperatorId()).isNull();
        assertThat(captor.getValue().getOperatorName()).isNull();
        assertThat(captor.getValue().getCommandType()).isEqualTo("UPDATE");
    }

    @Test
    void userDeleteIsAudited() throws Throwable {
        when(provider.getObject()).thenReturn(auditLogMapper);
        MappedStatement statement = statement(UserMapper.class.getName() + ".physicalDelete",
                "DELETE FROM t_user WHERE id = ?", SqlCommandType.DELETE);

        interceptor.intercept(invocation(statement, 1L));

        ArgumentCaptor<org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity> captor =
                ArgumentCaptor.forClass(org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity.class);
        verify(auditLogMapper).insert(captor.capture());
        // INSERT/UPDATE/DELETE 三种命令都要记：漏掉 DELETE，最该留痕的删数据就成了盲区
        assertThat(captor.getValue().getCommandType()).isEqualTo("DELETE");
    }

    @Test
    void longSqlIsTruncatedToColumnWidth() throws Throwable {
        when(provider.getObject()).thenReturn(auditLogMapper);
        String longSql = "INSERT INTO t_user (username) VALUES (" + "x".repeat(1500) + ")";
        MappedStatement statement = statement(UserMapper.class.getName() + ".insert", longSql, SqlCommandType.INSERT);

        interceptor.intercept(invocation(statement, "alice"));

        ArgumentCaptor<org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity> captor =
                ArgumentCaptor.forClass(org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity.class);
        verify(auditLogMapper).insert(captor.capture());
        assertThat(captor.getValue().getSqlText()).hasSize(1000);
    }

    @Test
    void nestedAuditInsertDoesNotRecurse() throws Throwable {
        when(provider.getObject()).thenReturn(auditLogMapper);
        MappedStatement statement = statement(UserMapper.class.getName() + ".insert",
                "INSERT INTO t_user (username) VALUES (?)", SqlCommandType.INSERT);
        Invocation nested = invocation(statement, "alice");

        // 模拟真实链路：审计写入本身又会经过同一个拦截器
        when(auditLogMapper.insert(any(org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity.class)))
                .thenAnswer(inv -> {
                    interceptor.intercept(nested);
                    return 1;
                });

        assertThat(interceptor.intercept(invocation(statement, "alice"))).isEqualTo("ok");

        verify(auditLogMapper, times(1)).insert(any(org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity.class));
        verify(nested).proceed();
    }

    @Test
    void auditInsertFailureDoesNotBreakTheBusinessWrite() throws Throwable {
        when(provider.getObject()).thenReturn(auditLogMapper);
        when(auditLogMapper.insert(any(AuditLogEntity.class)))
                .thenThrow(new org.springframework.dao.DataAccessException("t_audit_log 不存在") {
                });
        MappedStatement statement = statement(UserMapper.class.getName() + ".insert",
                "INSERT INTO t_user (username) VALUES (?)", SqlCommandType.INSERT);
        Invocation invocation = invocation(statement, "alice");

        // 拦截点在 proceed() 之后：这里若把异常放出去，业务写入（已执行）会被连带回滚或变成 500
        assertThat(interceptor.intercept(invocation)).isEqualTo("ok");
        verify(invocation).proceed();
    }

    @Test
    void truncationNeverSplitsASurrogatePair() throws Throwable {
        when(provider.getObject()).thenReturn(auditLogMapper);
        // 前 999 个 char 是 ASCII，第 1000 个 char 正好是表情的代理对前半
        String longSql = "INSERT INTO t_user (username) VALUES ('" + "x".repeat(960) + "\uD83D\uDE00')";
        MappedStatement statement = statement(UserMapper.class.getName() + ".insert", longSql, SqlCommandType.INSERT);

        interceptor.intercept(invocation(statement, "alice"));

        ArgumentCaptor<AuditLogEntity> captor = ArgumentCaptor.forClass(AuditLogEntity.class);
        verify(auditLogMapper).insert(captor.capture());
        String sqlText = captor.getValue().getSqlText();
        assertThat(sqlText).hasSize(999);
        // 切掉半个代理对，落 utf8mb4 列就是 "Incorrect string value"
        assertThat(Character.isHighSurrogate(sqlText.charAt(sqlText.length() - 1))).isFalse();
    }

    @Test
    void overlongOperatorIsTruncatedToColumnWidthInsteadOfLosingTheRecord() throws Throwable {
        when(provider.getObject()).thenReturn(auditLogMapper);
        // 操作人来自请求头，客户端能随意塞：33 个字符就会让 operator_id VARCHAR(32) 撞 Data too long，
        // 而那个异常会被吞掉——写操作成功、一条痕迹都没有，比截断残缺严重得多
        OperatorContext.set(new Operator("x".repeat(40), "y".repeat(40)));
        MappedStatement statement = statement(UserMapper.class.getName() + ".insert",
                "INSERT INTO t_user (username) VALUES (?)", SqlCommandType.INSERT);

        interceptor.intercept(invocation(statement, "alice"));

        ArgumentCaptor<AuditLogEntity> captor = ArgumentCaptor.forClass(AuditLogEntity.class);
        verify(auditLogMapper).insert(captor.capture());
        assertThat(captor.getValue().getOperatorId()).hasSize(32);
        assertThat(captor.getValue().getOperatorName()).hasSize(32);
    }

    @Test
    void nullValueTruncatesToNull() {
        assertThat(AuditLogInterceptor.truncate(null, 32)).isNull();
    }

    private static MappedStatement statement(String id, String sql, SqlCommandType type) {
        SqlSource sqlSource = parameterObject ->
                new BoundSql(CONFIGURATION, sql, List.of(), parameterObject);
        return new MappedStatement.Builder(CONFIGURATION, id, sqlSource, type).build();
    }

    private static Invocation invocation(MappedStatement statement, Object parameter) throws Throwable {
        Invocation invocation = mock(Invocation.class);
        when(invocation.getArgs()).thenReturn(new Object[]{statement, parameter});
        when(invocation.proceed()).thenReturn("ok");
        return invocation;
    }
}