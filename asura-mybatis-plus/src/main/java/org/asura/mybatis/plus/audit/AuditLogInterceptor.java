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
 * 注意：拦截器在事务内执行，审计写入与业务写入同生共死；需要"业务回滚但审计保留"时
 * 应改成发事件到事务外，这里刻意保持简单。
 */
@Component
@Intercepts(@Signature(type = Executor.class, method = "update",
        args = {MappedStatement.class, Object.class}))
public class AuditLogInterceptor implements Interceptor {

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
        AuditLogEntity entity = new AuditLogEntity();
        Operator operator = OperatorContext.current();
        entity.setOperatorId(operator == null ? null : operator.id());
        entity.setOperatorName(operator == null ? null : operator.name());
        entity.setTableName("t_user");
        entity.setCommandType(statement.getSqlCommandType().name());
        // 必须传真实参数再取 BoundSql：动态 SQL 的 <if>/<foreach> 段只有拿到参数才拼得出来，
        // 传 null 会得到一条缺列、缺条件、跑不通的半截 SQL
        entity.setSqlText(truncate(statement.getBoundSql(parameter).getSql()));
        entity.setOccurredAt(LocalDateTime.now());
        RECORDING.set(true);
        try {
            auditLogMapper.getObject().insert(entity);
        } finally {
            RECORDING.remove();
        }
    }

    private static String truncate(String sql) {
        String normalized = sql.replaceAll("\\s+", " ").trim();
        return normalized.length() <= 1000 ? normalized : normalized.substring(0, 1000);
    }
}
