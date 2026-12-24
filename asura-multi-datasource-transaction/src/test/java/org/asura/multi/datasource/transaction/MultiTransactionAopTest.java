package org.asura.multi.datasource.transaction;

import org.asura.multi.datasource.transaction.annotation.MultiTransactional;
import org.asura.multi.datasource.transaction.aop.MultiTransactionAop;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 多数据源事务切面的纯单元测试。
 *
 * <p>这段编排逻辑不需要数据库：只要两个事务管理器被开启/提交/回滚的次数和顺序对，
 * 就能证明"全部成功才提交、任一失败全回滚"。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MultiTransactionAopTest {

    @Mock
    private ApplicationContext applicationContext;

    @Mock
    private PlatformTransactionManager mysqlManager;

    @Mock
    private PlatformTransactionManager mongoManager;

    @Mock
    private TransactionStatus mysqlStatus;

    @Mock
    private TransactionStatus mongoStatus;

    @Mock
    private ProceedingJoinPoint joinPoint;

    @Mock
    private MultiTransactional multiTransactional;

    private MultiTransactionAop aop;

    @BeforeEach
    void setUp() {
        aop = new MultiTransactionAop(applicationContext);
        when(applicationContext.getBean("mysqlTm", PlatformTransactionManager.class)).thenReturn(mysqlManager);
        when(applicationContext.getBean("mongoTm", PlatformTransactionManager.class)).thenReturn(mongoManager);
        when(mysqlManager.getTransaction(any())).thenReturn(mysqlStatus);
        when(mongoManager.getTransaction(any())).thenReturn(mongoStatus);
        when(multiTransactional.transactionManager()).thenReturn(new String[]{"mysqlTm", "mongoTm"});
    }

    @Test
    void commitsBothManagersWhenMethodSucceeds() throws Throwable {
        when(joinPoint.proceed()).thenReturn("ok");

        Object result = aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional);

        assertSame("ok", result);
        verify(mysqlManager).commit(mysqlStatus);
        verify(mongoManager).commit(mongoStatus);
        verify(mysqlManager, never()).rollback(any());
        verify(mongoManager, never()).rollback(any());
    }

    @Test
    void commitsInReverseOrderOfBegin() throws Throwable {
        when(joinPoint.proceed()).thenReturn("ok");

        aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional);

        // 后开启的先提交，与资源嵌套顺序一致
        InOrder order = inOrder(mongoManager, mysqlManager);
        order.verify(mongoManager).commit(mongoStatus);
        order.verify(mysqlManager).commit(mysqlStatus);
    }

    @Test
    void rollsBackBothManagersWhenMethodThrows() throws Throwable {
        IllegalStateException failure = new IllegalStateException("boom");
        when(joinPoint.proceed()).thenThrow(failure);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional));

        assertSame(failure, thrown, "原始异常必须原样抛出，不能被包装或吞掉");
        verify(mysqlManager).rollback(mysqlStatus);
        verify(mongoManager).rollback(mongoStatus);
        verify(mysqlManager, never()).commit(any());
        verify(mongoManager, never()).commit(any());
    }

    @Test
    void rollsBackWithoutCommittingWhenSecondManagerCannotBeResolved() throws Throwable {
        when(multiTransactional.transactionManager()).thenReturn(new String[]{"mysqlTm", "missingTm"});
        when(joinPoint.proceed()).thenReturn("ok");

        assertThrows(RuntimeException.class,
                () -> aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional));

        verify(mysqlManager).rollback(mysqlStatus);
        verify(mysqlManager, never()).commit(mysqlStatus);
        verify(joinPoint, never()).proceed();
    }

    @Test
    void skipsTransactionManagementWhenNoManagerConfigured() throws Throwable {
        when(multiTransactional.transactionManager()).thenReturn(new String[0]);
        when(joinPoint.proceed()).thenReturn("ok");

        Object result = aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional);

        assertSame("ok", result);
        verify(mysqlManager, never()).getTransaction(any());
        verify(mongoManager, never()).getTransaction(any());
    }

    @Test
    void keepsOriginalExceptionWhenRollbackItselfFails() throws Throwable {
        IllegalStateException failure = new IllegalStateException("业务异常");
        when(joinPoint.proceed()).thenThrow(failure);
        org.mockito.Mockito.doThrow(new RuntimeException("回滚也炸了"))
                .when(mysqlManager).rollback(mysqlStatus);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional));

        assertSame(failure, thrown, "回滚失败不能覆盖业务异常");
        verify(mongoManager).rollback(mongoStatus);
    }

    @Test
    void rollsBackRemainingManagersWhenCommitFails() throws Throwable {
        // 后开的先提交：mongo 先提交并失败，mysql 还没提交——它必须被回滚，
        // 否则 TransactionSynchronization 和连接会一直挂在线程上，后续请求复用这个脏事务
        org.mockito.Mockito.doThrow(new RuntimeException("提交失败"))
                .when(mongoManager).commit(mongoStatus);
        when(joinPoint.proceed()).thenReturn("ok");

        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional));

        assertThat(thrown).hasMessageContaining("提交失败");
        verify(mysqlManager).rollback(mysqlStatus);
        verify(mysqlManager, never()).commit(mysqlStatus);
    }

    @Test
    void commitFailureLogsHowManyAlreadyCommitted() throws Throwable {
        // 后开的先提交：mongo 成功、mysql 失败。日志里那句「已提交 N 个（...）」是运维事后核对
        // "部分提交"的唯一线索——计数写成 -1 等于告诉人"什么都没提交"，比不写还糟
        when(joinPoint.proceed()).thenReturn("ok");
        org.mockito.Mockito.doThrow(new RuntimeException("mysql 提交失败"))
                .when(mysqlManager).commit(mysqlStatus);

        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(MultiTransactionAop.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThrows(RuntimeException.class,
                    () -> aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional));
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .contains("已提交 1 个")
                .contains("mongoTm"));
        verify(mongoManager).commit(mongoStatus);
    }

    @Test
    void rejectsDuplicatedManagerName() throws Throwable {
        when(multiTransactional.transactionManager()).thenReturn(new String[]{"mysqlTm", "mysqlTm"});

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional));

        assertThat(thrown).hasMessageContaining("重复");
        // 第一个名字已经开了事务，第二个重复的必须在开启前就被拒——它不会开第二轮
        verify(mysqlManager, org.mockito.Mockito.times(1)).getTransaction(any());
        verify(mysqlManager).rollback(mysqlStatus);
        verify(joinPoint, never()).proceed();
    }

    @Test
    void rejectsBlankManagerNameBeforeOpeningAnything() throws Throwable {
        when(multiTransactional.transactionManager()).thenReturn(new String[]{"mysqlTm", " "});

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional));

        assertThat(thrown).hasMessageContaining("空名字");
        verify(mysqlManager).rollback(mysqlStatus);
        verify(joinPoint, never()).proceed();
    }

    @Test
    void rejectsNullManagerName() throws Throwable {
        // null 走 `== null` 那一侧，空白走 isBlank()，两个操作数都要有用例
        when(multiTransactional.transactionManager()).thenReturn(new String[]{null});

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional));

        assertThat(thrown).hasMessageContaining("空名字");
        verify(joinPoint, never()).proceed();
    }

    @Test
    void runsOutsideTransactionalInterceptor() {
        // 顺序必须显式声明：@EnableTransactionManagement 的 advisor 也是 LOWEST_PRECEDENCE，
        // 不写 @Order 时两者顺序不确定，内层 @Transactional 可能先于多库事务开启。
        // 同时又必须排在 ExposeInvocationInterceptor（HIGHEST_PRECEDENCE + 1）之后，
        // 否则 @annotation 的参数绑定拿不到当前 MethodInvocation，运行期直接炸
        Order order = MultiTransactionAop.class.getAnnotation(Order.class);

        assertThat(order).isNotNull();
        assertThat(order.value()).isEqualTo(Ordered.HIGHEST_PRECEDENCE + 10);
        assertThat(order.value()).isGreaterThan(Ordered.HIGHEST_PRECEDENCE + 1);
    }

    @Test
    void defersNewTransactionToOuterBoundaryWhenMethodRunsInsideOne() throws Throwable {
        // 外层已有 MySQL 事务：mysql 这一侧是"参与"、mongo 是"新建"。
        // 方法正常返回时不能自己提交 mongo，否则外层随后回滚 MySQL 就留下孤儿文档
        when(joinPoint.proceed()).thenReturn("ok");
        when(mysqlStatus.isNewTransaction()).thenReturn(false);
        when(mongoStatus.isNewTransaction()).thenReturn(true);
        List<org.springframework.transaction.support.TransactionSynchronization> registered = new ArrayList<>();
        try (org.mockito.MockedStatic<org.springframework.transaction.support.TransactionSynchronizationManager> tsm =
                     org.mockito.Mockito.mockStatic(org.springframework.transaction.support.TransactionSynchronizationManager.class)) {
            tsm.when(org.springframework.transaction.support.TransactionSynchronizationManager::isActualTransactionActive)
                    .thenReturn(true);
            tsm.when(() -> org.springframework.transaction.support.TransactionSynchronizationManager
                            .registerSynchronization(any()))
                    .thenAnswer(invocation -> {
                        registered.add(invocation.getArgument(0));
                        return null;
                    });

            aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional);
        }

        verify(mongoManager, never()).commit(any());
        verify(mysqlManager, never()).commit(any());
        assertThat(registered).hasSize(1);

        registered.get(0).afterCompletion(
                org.springframework.transaction.support.TransactionSynchronization.STATUS_COMMITTED);

        // 外层提交 → 补提交 mongo；mysql 是参与型，由外层提交，这里不能再动
        verify(mongoManager).commit(mongoStatus);
        verify(mysqlManager, never()).commit(any());
    }

    @Test
    void rollsBackDeferredTransactionWhenOuterRollsBack() throws Throwable {
        when(joinPoint.proceed()).thenReturn("ok");
        when(mongoStatus.isNewTransaction()).thenReturn(true);
        List<org.springframework.transaction.support.TransactionSynchronization> registered = new ArrayList<>();
        try (org.mockito.MockedStatic<org.springframework.transaction.support.TransactionSynchronizationManager> tsm =
                     org.mockito.Mockito.mockStatic(org.springframework.transaction.support.TransactionSynchronizationManager.class)) {
            tsm.when(org.springframework.transaction.support.TransactionSynchronizationManager::isActualTransactionActive)
                    .thenReturn(true);
            tsm.when(() -> org.springframework.transaction.support.TransactionSynchronizationManager
                            .registerSynchronization(any()))
                    .thenAnswer(invocation -> {
                        registered.add(invocation.getArgument(0));
                        return null;
                    });

            aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional);
        }

        registered.get(0).afterCompletion(
                org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK);

        verify(mongoManager).rollback(mongoStatus);
        verify(mongoManager, never()).commit(any());
    }

    @Test
    void deferredCommitFailureIsLoggedInsteadOfEscapingFromAfterCompletion() throws Throwable {
        // 外层已经提交，Mongo 提交时炸了：这时候抛出去只会被 Spring 记一笔、还会打断外层清理，
        // 所以必须自己吞掉并留 error 日志（数据要不要人工核对，日志里说清楚）
        when(joinPoint.proceed()).thenReturn("ok");
        when(mongoStatus.isNewTransaction()).thenReturn(true);
        // MySQL 也必须是"本切面新建的"，才能验证"提交失败后剩余事务被回滚"：
        // 否则 owned 里只有 Mongo 一项，提交失败后栈是空的，断言不到任何回滚
        when(mysqlStatus.isNewTransaction()).thenReturn(true);
        org.mockito.Mockito.doThrow(new RuntimeException("mongo commit failed"))
                .when(mongoManager).commit(mongoStatus);
        List<org.springframework.transaction.support.TransactionSynchronization> registered = new ArrayList<>();
        try (org.mockito.MockedStatic<org.springframework.transaction.support.TransactionSynchronizationManager> tsm =
                     org.mockito.Mockito.mockStatic(org.springframework.transaction.support.TransactionSynchronizationManager.class)) {
            tsm.when(org.springframework.transaction.support.TransactionSynchronizationManager::isActualTransactionActive)
                    .thenReturn(true);
            tsm.when(() -> org.springframework.transaction.support.TransactionSynchronizationManager
                            .registerSynchronization(any()))
                    .thenAnswer(invocation -> {
                        registered.add(invocation.getArgument(0));
                        return null;
                    });

            aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional);
        }

        // 不抛异常，外层事务的收尾不会被这个失败打断
        registered.get(0).afterCompletion(
                org.springframework.transaction.support.TransactionSynchronization.STATUS_COMMITTED);
        verify(mongoManager).commit(mongoStatus);
        // 关键断言：Mongo 提交失败后，还没提交的 MySQL 必须回滚，不能留在"既没提交也没回滚"的状态
        verify(mysqlManager).rollback(mysqlStatus);
        verify(mysqlManager, never()).commit(mysqlStatus);
    }

    @Test
    void skipsDeferralWhenThereIsNothingNewToCommit() throws Throwable {
        // 两个 status 都是"参与"（调用方已经全开好了）：没有需要延迟的事务，不该注册回调
        when(joinPoint.proceed()).thenReturn("ok");
        when(mysqlStatus.isNewTransaction()).thenReturn(false);
        when(mongoStatus.isNewTransaction()).thenReturn(false);
        try (org.mockito.MockedStatic<org.springframework.transaction.support.TransactionSynchronizationManager> tsm =
                     org.mockito.Mockito.mockStatic(org.springframework.transaction.support.TransactionSynchronizationManager.class)) {
            tsm.when(org.springframework.transaction.support.TransactionSynchronizationManager::isActualTransactionActive)
                    .thenReturn(true);

            aop.invokeWithinMultipleTransactions(joinPoint, multiTransactional);

            tsm.verify(() -> org.springframework.transaction.support.TransactionSynchronizationManager
                    .registerSynchronization(any()), never());
        }
    }

    @Test
    void pointcutMethodIsInvocable() {
        // @Pointcut 的方法体是空的，只有 Spring 解析切点时会调用；这里显式调一次，
        // 避免"切点定义方法从未执行"在覆盖率上看起来像未完成
        aop.multiTransactionalMethods();
    }
}
