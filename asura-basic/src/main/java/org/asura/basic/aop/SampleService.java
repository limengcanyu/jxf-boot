package org.asura.basic.aop;

/** AOP 演示的目标服务 */
public interface SampleService {

    /** 正常返回，用来观察四层切面的执行顺序 */
    String compute();

    /** 抛异常，用来观察 AfterThrowing */
    String computeAndFail();
}
