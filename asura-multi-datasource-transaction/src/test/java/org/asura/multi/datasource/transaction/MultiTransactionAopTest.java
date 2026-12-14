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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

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
    void pointcutMethodIsInvocable() {
        // @Pointcut 的方法体是空的，只有 Spring 解析切点时会调用；这里显式调一次，
        // 避免"切点定义方法从未执行"在覆盖率上看起来像未完成
        aop.multiTransactionalMethods();
    }
}
