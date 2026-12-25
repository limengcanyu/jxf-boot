package org.asura.flowable.delegate;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.flowable.engine.delegate.DelegateExecution;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 两个 BPMN 回调：结束监听器只读不写，归档 delegate 要回写 archived=true。
 */
class LeaveDelegatesTest {

    @Test
    @DisplayName("结束监听器：读取 approved 与 businessKey，不修改流程")
    void resultListenerReadsOnly() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getVariable("approved")).thenReturn(true);
        when(execution.getProcessInstanceBusinessKey()).thenReturn("BK-1");
        when(execution.getCurrentActivityId()).thenReturn("end-approved");

        new LeaveResultListener().notify(execution);

        verify(execution).getVariable("approved");
        verify(execution).getProcessInstanceBusinessKey();
        verify(execution).getCurrentActivityId();
    }

    @Test
    @DisplayName("归档 delegate：写 archived=true")
    void archiveDelegateWritesFlag() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getVariable("applicant")).thenReturn("alice");
        when(execution.getProcessInstanceBusinessKey()).thenReturn("BK-1");
        when(execution.getProcessInstanceId()).thenReturn("pi-1");

        new LeaveArchiveDelegate().execute(execution);

        verify(execution).setVariable("archived", true);
    }

    @Test
    @DisplayName("归档 delegate：applicant 不是字符串（比如数字）也不抛 ClassCastException，且日志里是转换后的值")
    void archiveDelegateAcceptsNonStringApplicant() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getVariable("applicant")).thenReturn(1001);
        when(execution.getProcessInstanceBusinessKey()).thenReturn("BK-2");
        when(execution.getProcessInstanceId()).thenReturn("pi-2");

        String logged = runCapturingLog(execution);

        verify(execution).setVariable("archived", true);
        // 转换结果只出现在这条日志里：`applicant` 为 null 时日志写成 "applicant=null"，
        // 归档记录上就只剩业务键、对不上人。所以这里必须看日志文本，不能只看 archived。
        assertThat(logged).contains("businessKey=BK-2", "applicant=1001", "processInstanceId=pi-2");
    }

    @Test
    @DisplayName("归档 delegate：applicant 缺失也不炸，日志里明确写成 null")
    void archiveDelegateToleratesMissingApplicant() {
        DelegateExecution execution = mock(DelegateExecution.class);
        when(execution.getProcessInstanceBusinessKey()).thenReturn("BK-3");
        when(execution.getProcessInstanceId()).thenReturn("pi-3");

        String logged = runCapturingLog(execution);

        verify(execution).setVariable("archived", true);
        assertThat(logged).contains("businessKey=BK-3", "applicant=null");
    }

    /** 跑一次归档并返回它输出的那条日志（归档的入参只体现在日志里）。 */
    private static String runCapturingLog(DelegateExecution execution) {
        Logger logger = (Logger) LoggerFactory.getLogger(LeaveArchiveDelegate.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            new LeaveArchiveDelegate().execute(execution);
        } finally {
            logger.detachAppender(appender);
        }
        assertThat(appender.list).hasSize(1);
        return appender.list.getFirst().getFormattedMessage();
    }
}
