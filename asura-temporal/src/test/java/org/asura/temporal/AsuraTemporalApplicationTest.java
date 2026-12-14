package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 启动类：主方法把上下文跑起来之后，必须把工作流与活动注册到任务队列上。
 *
 * <p>这段最容易漏：{@code factory.start()} 少一行，进程照样启动、HTTP 接口照样能调，
 * 但所有工作流都停在"没有 worker 消费"，只有等到超时才有人发现。
 *
 * <p>手法是构造 {@link SpringApplication} 与 {@link WorkerFactory} 的 mock：
 * 真实运行会去连 :7233 的 temporal server，测试环境不该依赖它。</p>
 */
class AsuraTemporalApplicationTest {

    @Test
    @DisplayName("main 启动上下文后注册工作流 + 活动，并 start 工厂")
    void mainStartsWorkerWithWorkflowAndActivities() {
        ConfigurableApplicationContext context = mock(ConfigurableApplicationContext.class);
        WorkflowClient client = mock(WorkflowClient.class);
        OrderActivityImpl activity = mock(OrderActivityImpl.class);
        when(context.getBean(WorkflowClient.class)).thenReturn(client);
        when(context.getBean(OrderActivityImpl.class)).thenReturn(activity);

        WorkerFactory factory = mock(WorkerFactory.class);
        Worker worker = mock(Worker.class);
        when(factory.newWorker(AsuraTemporalApplication.TASK_QUEUE)).thenReturn(worker);

        try (MockedConstruction<SpringApplication> app =
                     mockConstruction(SpringApplication.class,
                             (mock, ctx) -> when(mock.run(any(String[].class))).thenReturn(context));
             MockedStatic<WorkerFactory> factories = mockStatic(WorkerFactory.class)) {

            factories.when(() -> WorkerFactory.newInstance(any(WorkflowClient.class)))
                    .thenReturn(factory);

            AsuraTemporalApplication.main(new String[]{});

            verify(factory).newWorker(AsuraTemporalApplication.TASK_QUEUE);
            verify(worker).registerWorkflowImplementationTypes(OrderWorkflowImpl.class);
            verify(worker).registerActivitiesImplementations(activity);
            verify(factory).start();
        }
    }

    @Test
    @DisplayName("启动类可以被实例化（隐式构造器没有变成 private）")
    void applicationClassIsInstantiable() {
        assertThat(new AsuraTemporalApplication()).isNotNull();
    }

    @Test
    @DisplayName("扫描包名必须指向本模块真实包（写错时 Mapper 不注册，用到才炸）")
    void mapperScanPointsToThisPackage() {
        var scan = AsuraTemporalApplication.class
                .getAnnotation(org.mybatis.spring.annotation.MapperScan.class);

        assertThat(scan).isNotNull();
        assertThat(scan.value()).containsExactly("org.asura.temporal");
    }
}