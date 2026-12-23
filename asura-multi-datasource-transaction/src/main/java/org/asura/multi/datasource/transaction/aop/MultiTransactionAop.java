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
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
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
 * <p><b>事务边界在外层时要跟着外层走。</b>被注解的方法外面若还套着 {@code @Transactional}
 * （默认走 MySQL 管理器），那么 MySQL 那一侧是"参与"而非"新建"，但 Mongo 一定是新建的。
 * 此时若本切面照常提交，外层随后回滚 MySQL 就得到"Mongo 有文档、MySQL 没行"的孤儿数据。
 * 所以入口先采样 {@code isActualTransactionActive()}，边界不在本层时把新建的事务注册到外层
 * {@code afterCompletion} 上，由外层的最终结果决定提交还是回滚。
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

    /**
     * 已开启的一个事务。
     *
     * <p>带上 bean 名而不是只有 manager 对象：两个 JDBC 管理器的类名都是
     * {@code DataSourceTransactionManager}，"部分提交"的 error 日志里只打类名等于没说是哪个库，
     * 而这正是唯一需要人工核对的那种故障。
     */
    private record Started(String name, PlatformTransactionManager manager, TransactionStatus status) {
    }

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

        // 必须在开启任何事务之前采样：切开事务之后这里恒为 true，判断不出事务边界在哪一层
        boolean transactionBoundaryIsHere = !TransactionSynchronizationManager.isActualTransactionActive();

        Deque<Started> started = new ArrayDeque<>();
        Set<String> seen = new LinkedHashSet<>();
        try {
            for (String name : names) {
                requireManagerName(name, seen);
                PlatformTransactionManager manager = applicationContext.getBean(name, PlatformTransactionManager.class);
                started.push(new Started(name, manager, manager.getTransaction(definition)));
                log.debug("开启事务：管理器={}", name);
            }
            Object result = pjp.proceed();
            if (transactionBoundaryIsHere) {
                // 提交也在 try 里：提交某个管理器失败时，deque 里剩下的（还没提交的）必须回滚，
                // 否则它们的连接和 TransactionSynchronization 会一直挂在当前线程上
                commitAll(started);
            } else {
                // 事务边界在外层（方法外面还套着 @Transactional）：本切面新建的事务必须等外层出结果。
                // 原来这里直接提交，实测结果是"外层回滚 MySQL、MongoDB 已提交"，Mongo 里留下孤儿文档
                deferToOuterTransaction(started);
            }
            return result;
        } catch (Throwable e) {
            rollbackAll(started);
            throw e;
        }
    }

    /**
     * 事务边界在外层时，把本切面新建的事务挂到外层的完成回调上。
     *
     * <p>参与已有事务的 status 由外层负责，这里只处理 {@code isNewTransaction()} 的那部分
     * （典型就是 Mongo：JDBC 那边可能早就被外层占住了）。
     *
     * <p>外层提交后再提交 Mongo，意味着"Mongo 提交失败"时 MySQL 已经落盘，只能记 error 让人工核对——
     * 这是没有 XA 的必然代价，但比"外层回滚、Mongo 已提交"好得多：后者是**静默的数据错误**。
     */
    private void deferToOuterTransaction(Deque<Started> started) {
        List<Started> owned = new ArrayList<>();
        for (Started entry : started) {
            if (entry.status().isNewTransaction()) {
                owned.add(entry);
            }
        }
        if (owned.isEmpty()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                // 副本顺序与 started 一致（栈顶在前），commitAll / rollbackAll 照旧逆序处理
                Deque<Started> pending = new ArrayDeque<>(owned);
                if (status == TransactionSynchronization.STATUS_COMMITTED) {
                    try {
                        commitAll(pending);
                    } catch (RuntimeException e) {
                        // afterCompletion 里抛异常只会被 Spring 记一笔，这里显式说明后果。
                        // 但"只记日志"是不够的：commitAll 失败时栈里剩下的还没提交，
                        // 此时外层事务已经结束，这些 TransactionStatus 既不会被提交也不会被回滚，
                        // 连接与 TransactionSynchronization 一直挂在（已清理的）线程上下文上。
                        // 所以必须先回滚剩下的，再记日志。
                        rollbackAll(pending);
                        log.error("外层事务已提交，但本切面的事务提交失败，剩余事务已回滚：请人工核对这些库的数据", e);
                    }
                } else {
                    rollbackAll(pending);
                }
            }
        });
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
    private void commitAll(Deque<Started> started) {
        int committed = 0;
        List<String> committedNames = new ArrayList<>();
        try {
            while (!started.isEmpty()) {
                Started entry = started.pop();
                entry.manager().commit(entry.status());
                committed++;
                committedNames.add(entry.name());
                log.debug("提交事务：管理器={}", entry.name());
            }
        } catch (RuntimeException e) {
            log.error("事务提交失败：已提交 {} 个（{}），剩余 {} 个将回滚。跨库无 XA，已提交的部分无法撤销，请人工核对",
                    committed, committedNames, started.size(), e);
            throw e;
        }
    }

    private void rollbackAll(Deque<Started> started) {
        while (!started.isEmpty()) {
            Started entry = started.pop();
            try {
                entry.manager().rollback(entry.status());
                log.debug("回滚事务：管理器={}", entry.name());
            } catch (RuntimeException e) {
                // 回滚失败不能覆盖原始异常，否则真正的失败原因会被吞掉
                log.error("回滚事务失败：管理器={}", entry.name(), e);
            }
        }
    }
}
