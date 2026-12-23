package org.asura.mybatis.plus.audit;

import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.AuditLogMapper;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 写审计日志的 MyBatis 拦截器。
 * <p>
 * 与老代码的差别：
 * <ul>
 *   <li>用 {@code MappedStatement.getId()} 精确判断"是不是用户表的写操作"，而不是靠 SQL 里
 *       是否包含某张表的字符串——后者既漏判又能被 SQL 文本骗过。</li>
 *   <li>用 ThreadLocal 标记"正在写审计"，而不是"SQL 里含 audit 就跳过"，递归保护不依赖 SQL。</li>
 *   <li>只记语句模板，不把参数拼进去：拼参数等于把用户数据抄一份进日志，还引入注入面。</li>
 * </ul>
 * 失败策略：<b>审计写不进去只记 error 日志，绝不让业务失败</b>。
 * 拦截点在 {@code proceed()} 之后，此时业务 SQL 已经执行；若把审计异常继续抛出，
 * 同一事务会被整体回滚（业务写入白做），非事务场景则接口 500、调用方重试造成重复写入——
 * 用"审计表故障"换"业务不可用"是本末倒置。需要强一致留痕时，应改成业务事务内写 outbox、
 * 事务外消费落库，而不是在这里抛异常。
 */
@Component
@Intercepts(@Signature(type = Executor.class, method = "update",
        args = {MappedStatement.class, Object.class}))
public class AuditLogInterceptor implements Interceptor {

    /** 审计列宽：{@code t_audit_log.sql_text} 是 1000 字符。 */
    private static final int MAX_SQL_TEXT = 1000;

    /**
     * {@code t_audit_log.operator_id} / {@code operator_name} 都是 32 字符，而操作人来自
     * {@code X-Operator-Id} 请求头——完全由客户端决定。不截断的话，一个 33 字符的头就会让
     * 审计 insert 撞 {@code Data too long}，异常被吞掉，这次写操作**一点痕迹都不留**，
     * 而调用方以为成功了。留痕宁可残缺也不能整条丢。
     */
    private static final int MAX_OPERATOR_LENGTH = 32;

    private static final Logger log = LoggerFactory.getLogger(AuditLogInterceptor.class);

    private static final ThreadLocal<Boolean> RECORDING = new ThreadLocal<>();

    private final ObjectProvider<AuditLogMapper> auditLogMapper;

    public AuditLogInterceptor(ObjectProvider<AuditLogMapper> auditLogMapper) {
        this.auditLogMapper = auditLogMapper;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        MappedStatement statement = (MappedStatement) invocation.getArgs()[0];
        if (!shouldAudit(statement)) {
            return invocation.proceed();
        }
        Object result = invocation.proceed();
        record(statement, invocation.getArgs()[1]);
        return result;
    }

    private boolean shouldAudit(MappedStatement statement) {
        if (Boolean.TRUE.equals(RECORDING.get())) {
            return false;
        }
        if (!statement.getId().startsWith(UserMapper.class.getName() + ".")) {
            return false;
        }
        SqlCommandType type = statement.getSqlCommandType();
        return type == SqlCommandType.INSERT || type == SqlCommandType.UPDATE || type == SqlCommandType.DELETE;
    }

    private void record(MappedStatement statement, Object parameter) {
        // 能走到这里说明 shouldAudit 已经确认过"当前线程不在记录中"，
        // 所以结束后直接 remove 即可，不需要保存/恢复外层值
        RECORDING.set(Boolean.TRUE);
        try {
            AuditLogEntity entity = new AuditLogEntity();
            Operator operator = OperatorContext.current();
            entity.setOperatorId(operator == null ? null : truncate(operator.id(), MAX_OPERATOR_LENGTH));
            entity.setOperatorName(operator == null ? null : truncate(operator.name(), MAX_OPERATOR_LENGTH));
            entity.setTableName("t_user");
            entity.setCommandType(statement.getSqlCommandType().name());
            // 必须传真实参数再取 BoundSql：动态 SQL 的 <if>/<foreach> 段只有拿到参数才拼得出来，
            // 传 null 会得到一条缺列、缺条件、跑不通的半截 SQL
            entity.setSqlText(truncate(statement.getBoundSql(parameter).getSql(), MAX_SQL_TEXT));
            entity.setOccurredAt(LocalDateTime.now());
            auditLogMapper.getObject().insert(entity);
        } catch (Exception e) {
            log.error("写审计日志失败，本次留痕已跳过（业务不受影响）：statement={}", statement.getId(), e);
        } finally {
            RECORDING.remove();
        }
    }

    static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        int length = normalized.length();
        if (length <= max) {
            return normalized;
        }
        int end = max;
        // 按 char 硬切可能把 emoji 之类的代理对切成半个，落 utf8mb4 列会报 "Incorrect string value"
        if (Character.isHighSurrogate(normalized.charAt(end - 1))) {
            end--;
        }
        return normalized.substring(0, end);
    }
}
