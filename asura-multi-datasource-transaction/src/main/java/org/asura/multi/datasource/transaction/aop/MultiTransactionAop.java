package org.asura.multi.datasource.transaction.aop;

import org.asura.multi.datasource.transaction.annotation.MultiTransactional;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 多数据源事务切面：按 {@link MultiTransactional#transactionManager()} 里列出的名字，
 * 依次向每个事务管理器开启事务，方法正常返回才全部提交，抛异常则全部回滚。
 *
 * <p>原实现有三个版本同时存在：固定写死两个管理器的 `MultiTransactionAop`、
 * {@code MultiTransactionDynamicAop}（按注解参数动态取）、{@code MultiTransactionStaticAop}（被注释掉）。
 * 动态版与写死版**都标了 {@code @Component} 和 {@code @Aspect}、切的是同一个注解**——每调一次被注解的方法，
 * 就会在同一个线程里嵌套开启两轮事务，第二个切面拿到的是参与已有事务的 status，提交/回滚语义完全错乱。
 *
 * <p>第一次整改只删了被注释掉的静态版，动态版一直留到现在（2026-12 复核时才发现它还注册在容器里）。
 * 现在只保留本类，动态版已删除——它自己还有两处更严重的毛病：`getBean` 抛异常时已开启的事务不回滚，
 * 回滚循环用 {@code ObjectUtils.isEmpty(deque.peek())} 判断，deque 里放的是非空 Map，条件恒为 false。
 *
 * <p>开启顺序 = 注解里的书写顺序，提交/回滚按<b>逆序</b>（后开的先关），与资源嵌套顺序一致。
 *
 * <p>顺序必须显式声明：{@code @EnableTransactionManagement} 注册的 advisor 与 {@code @Aspect}
 * 默认都是 {@code LOWEST_PRECEDENCE}，不写 {@code @Order} 时嵌套顺序不确定，内层 {@code @Transactional}
 * 可能先于多库事务开启，回滚就落不到外层。
 */
@Aspect
@Component
// 必须排在 ExposeInvocationInterceptor（HIGHEST_PRECEDENCE + 1）之后：那个拦截器负责把当前
// MethodInvocation 放进线程变量，切面的 @annotation 参数绑定要靠它。直接写 HIGHEST_PRECEDENCE
// 会抢到它前面，运行期报 "Required to bind 2 arguments, but only bound 1"
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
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
        Set<String> seen = new LinkedHashSet<>();
        try {
            for (String name : names) {
                requireManagerName(name, seen);
                PlatformTransactionManager manager = applicationContext.getBean(name, PlatformTransactionManager.class);
                started.push(Map.entry(manager, manager.getTransaction(definition)));
                log.debug("开启事务：管理器={}", name);
            }
            Object result = pjp.proceed();
            // 提交也在 try 里：提交某个管理器失败时，deque 里剩下的（还没提交的）必须回滚，
            // 否则它们的连接和 TransactionSynchronization 会一直挂在当前线程上
            commitAll(started);
            return result;
        } catch (Throwable e) {
            rollbackAll(started);
            throw e;
        }
    }

    /**
     * 管理器名必须是"非空白 + 不重复"。
     *
     * <p>重复的名字会让同一个管理器开两次事务、提交两次：第二次 commit 直接抛
     * "Transaction is already completed"，把一个纯配置笔误变成运行期异常。
     * 空名字则会在 {@code getBean("")} 处抛一句 No bean named ''，看不出是注解写错了。</p>
     */
    private static void requireManagerName(String name, Set<String> seen) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("@MultiTransactional.transactionManager 里不能有空名字");
        }
        if (!seen.add(name)) {
            throw new IllegalArgumentException("@MultiTransactional.transactionManager 重复：" + name);
        }
    }

    /**
     * 逆序提交。任一提交失败都直接抛出，{@code started} 里剩下的由调用方的 catch 回滚。
     *
     * <p>这里必须记 error 而不是 debug：跨两个库没有 XA，先提交的那个已经落盘、回滚不回来，
     * 剩下的只能回滚——也就是"部分提交"。这种状态只能靠人工核对，日志要能直接定位是哪几个库。</p>
     */
    private void commitAll(Deque<Map.Entry<PlatformTransactionManager, TransactionStatus>> started) {
        int committed = 0;
        try {
            while (!started.isEmpty()) {
                Map.Entry<PlatformTransactionManager, TransactionStatus> entry = started.pop();
                entry.getKey().commit(entry.getValue());
                committed++;
                log.debug("提交事务：管理器={}", entry.getKey().getClass().getSimpleName());
            }
        } catch (RuntimeException e) {
            log.error("事务提交失败：已提交 {} 个管理器，剩余 {} 个将回滚。跨库无 XA，已提交的部分无法撤销，请人工核对",
                    committed, started.size(), e);
            throw e;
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
