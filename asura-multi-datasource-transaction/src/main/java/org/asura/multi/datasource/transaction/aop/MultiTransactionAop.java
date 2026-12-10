package org.asura.multi.datasource.transaction.aop;

import org.asura.multi.datasource.transaction.annotation.MultiTransactional;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

/**
 * 多数据源事务切面：按 {@link MultiTransactional#transactionManager()} 里列出的名字，
 * 依次向每个事务管理器开启事务，方法正常返回才全部提交，抛异常则全部回滚。
 *
 * <p>原实现有三个版本同时存在：{@code MultiTransactionAop}（固定写死 MySQL + Mongo 两个管理器）、
 * {@code MultiTransactionDynamicAop}（按注解参数动态取）、{@code MultiTransactionStaticAop}（被注释掉）。
 * **前两个都标了 {@code @Component} 和 {@code @Aspect}、切的是同一个注解**——每调一次被注解的方法，
 * 就会在同一个线程里嵌套开启两轮事务，第二个切面拿到的是参与已有事务的 status，提交/回滚语义完全错乱。
 * 现在只保留动态版，其余两个删除。
 *
 * <p>开启顺序 = 注解里的书写顺序，提交/回滚按<b>逆序</b>（后开的先关），与资源嵌套顺序一致。
 */
@Aspect
@Component
public class MultiTransactionAop {

    private static final Logger log = LoggerFactory.getLogger(MultiTransactionAop.class);

    private final ApplicationContext applicationContext;

    /** 事务定义：传播行为 REQUIRED、默认隔离级别，与原实现保持一致。 */
    private final TransactionDefinition definition = new DefaultTransactionDefinition();

    public MultiTransactionAop(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    @Pointcut("@annotation(org.asura.multi.datasource.transaction.annotation.MultiTransactional)")
    public void multiTransactionalMethods() {
    }

    @Around("@annotation(multiTransactional)")
    public Object invokeWithinMultipleTransactions(ProceedingJoinPoint pjp, MultiTransactional multiTransactional)
            throws Throwable {
        String[] names = multiTransactional.transactionManager();
        if (names.length == 0) {
            // 没写管理器等于不需要事务，直接放过——原来这种情况下两个管理器都会被开启
            return pjp.proceed();
        }

        Deque<Map.Entry<PlatformTransactionManager, TransactionStatus>> started = new ArrayDeque<>();
        Object result;
        try {
            for (String name : names) {
                PlatformTransactionManager manager = applicationContext.getBean(name, PlatformTransactionManager.class);
                started.push(Map.entry(manager, manager.getTransaction(definition)));
                log.debug("开启事务：管理器={}", name);
            }
            result = pjp.proceed();
        } catch (Throwable e) {
            // 开启阶段就失败（比如某个管理器名不存在）时，已经开的事务也必须回滚，否则连接被挂住
            rollbackAll(started);
            throw e;
        }
        commitAll(started);
        return result;
    }

    private void commitAll(Deque<Map.Entry<PlatformTransactionManager, TransactionStatus>> started) {
        while (!started.isEmpty()) {
            Map.Entry<PlatformTransactionManager, TransactionStatus> entry = started.pop();
            entry.getKey().commit(entry.getValue());
            log.debug("提交事务：管理器={}", entry.getKey().getClass().getSimpleName());
        }
    }

    private void rollbackAll(Deque<Map.Entry<PlatformTransactionManager, TransactionStatus>> started) {
        while (!started.isEmpty()) {
            Map.Entry<PlatformTransactionManager, TransactionStatus> entry = started.pop();
            try {
                entry.getKey().rollback(entry.getValue());
                log.debug("回滚事务：管理器={}", entry.getKey().getClass().getSimpleName());
            } catch (RuntimeException e) {
                // 回滚失败不能覆盖原始异常，否则真正的失败原因会被吞掉
                log.error("回滚事务失败：管理器={}", entry.getKey().getClass().getSimpleName(), e);
            }
        }
    }
}
