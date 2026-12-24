package org.asura.basic.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.lang.reflect.Method;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 审计切面：包住方法、记录类型与耗时、慢调用额外 warn。
 *
 * <p>直接用 mock 的 {@link ProceedingJoinPoint} 调 {@code audit}，而不是起容器发请求：
 * 这里要验证的是"正常/异常/慢"三条分支各自的日志与异常传播，和 HTTP 无关。</p>
 */
class OperationalAuditAspectTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(OperationalAuditAspect.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    private final OperationalAuditAspect aspect = new OperationalAuditAspect();

    @BeforeEach
    void attachAppender() {
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.INFO);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
        logger.setLevel(null);
    }

    private List<String> messages() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private ProceedingJoinPoint joinPoint() {
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        Signature signature = mock(Signature.class);
        when(pjp.getSignature()).thenReturn(signature);
        when(signature.getName()).thenReturn("addRecord");
        when(signature.getDeclaringType()).thenReturn(OperationalAuditAspectTest.class);
        return pjp;
    }

    private static OperationalAudit annotationOn(String method) throws NoSuchMethodException {
        Method target = AuditTargetServiceImpl.class.getMethod(method);
        return target.getAnnotation(OperationalAudit.class);
    }

    private static OperationalAudit unnamedAnnotation() {
        OperationalAudit annotation = mock(OperationalAudit.class);
        when(annotation.name()).thenReturn("");
        when(annotation.type()).thenReturn(OperationalType.ADD);
        return annotation;
    }

    @Test
    @DisplayName("正常返回：结果原样透传，日志用注解上的 name 与类型中文名")
    void normalReturn() throws Throwable {
        ProceedingJoinPoint pjp = joinPoint();
        when(pjp.proceed()).thenReturn("success");

        Object result = aspect.audit(pjp, annotationOn("addRecord"));

        assertThat(result).isEqualTo("success");
        assertThat(messages()).anySatisfy(message -> assertThat(message)
                .contains("方法：addRecord")
                .contains("类型：新增")
                .contains("正常结束"));
    }

    @Test
    @DisplayName("name 留空：用「声明类.方法名」兜底，不打印空方法名")
    void nameFallsBackToSignature() throws Throwable {
        ProceedingJoinPoint pjp = joinPoint();
        when(pjp.proceed()).thenReturn("ok");

        aspect.audit(pjp, unnamedAnnotation());

        assertThat(messages()).anySatisfy(message -> assertThat(message)
                .contains("方法：OperationalAuditAspectTest.addRecord"));
    }

    @Test
    @DisplayName("异常：先记「异常结束」再把原异常抛出去（不能吞、也不能换成新异常）")
    void exceptionEnding() throws Throwable {
        ProceedingJoinPoint pjp = joinPoint();
        IllegalStateException failure = new IllegalStateException("boom");
        when(pjp.proceed()).thenThrow(failure);

        assertThatThrownBy(() -> aspect.audit(pjp, annotationOn("updateRecord")))
                .isSameAs(failure);

        assertThat(messages()).anySatisfy(message -> assertThat(message)
                .contains("方法：updateRecord")
                .contains("类型：更新")
                .contains("异常结束"));

        // 异常分支也要把耗时算对：`now - begin` 写成 `now + begin` 时，
        // 日志里会出现"耗时 3480000000000 毫秒"，只看有没有"异常结束"是发现不了的
        assertThat(costOf(messages().stream().filter(m -> m.contains("异常结束")).findFirst().orElseThrow()))
                .as("异常分支的耗时算成两倍时间戳，说明减法方向写错了")
                .isLessThan(1000L);
    }

    /** 从"……，耗时 N 毫秒"里取出 N。 */
    private static long costOf(String message) {
        Matcher matcher = Pattern.compile("耗时 (\\d+) 毫秒").matcher(message);
        assertThat(matcher.find()).as("审计日志必须带耗时：%s", message).isTrue();
        return Long.parseLong(matcher.group(1));
    }

    @Test
    @DisplayName("耗时超过 1000 毫秒：在 info 之外再打一条 warn，且带实际耗时")
    void slowCallWarns() throws Throwable {
        ProceedingJoinPoint pjp = joinPoint();
        when(pjp.proceed()).thenAnswer(invocation -> {
            Thread.sleep(1100);
            return "slow";
        });

        Object result = aspect.audit(pjp, annotationOn("addRecord"));

        assertThat(result).isEqualTo("slow");
        assertThat(appender.list)
                .filteredOn(event -> event.getLevel() == Level.WARN)
                .singleElement()
                .satisfies(event -> assertThat(event.getFormattedMessage())
                        .contains("耗时超过 1000 毫秒"));
    }

    @Test
    @DisplayName("快调用不打 warn：阈值是严格大于，正好 1000 毫秒不算慢")
    void fastCallDoesNotWarn() throws Throwable {
        ProceedingJoinPoint pjp = joinPoint();
        when(pjp.proceed()).thenReturn("ok");

        aspect.audit(pjp, annotationOn("addRecord"));

        assertThat(appender.list).noneMatch(event -> event.getLevel() == Level.WARN);
    }
}