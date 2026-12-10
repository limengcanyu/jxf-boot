package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.worker.Worker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.temporal.worker.WorkerFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

// 包名必须与 OrderInfoMapper 实际所在包一致；原来写的是作者旧项目的 com.spring.boot.temporal，
// 扫描为空，Mapper 不会注册（只是本模块的业务代码还没用到它，所以没立刻报错）
@MapperScan("org.asura.temporal")
@SpringBootApplication
public class AsuraTemporalApplication {

	/** 工作流与活动的任务队列名。 */
	static final String TASK_QUEUE = "order-task-queue";

	private static final Logger log = LoggerFactory.getLogger(AsuraTemporalApplication.class);

	@Autowired
	private WorkflowClient workflowClient;

	@Autowired
	private OrderActivityImpl orderActivity;

	public static void main(String[] args) {
//		SpringApplication.run(SpringBootTemporalApplication.class, args);

		SpringApplication app = new SpringApplication(AsuraTemporalApplication.class);
		ConfigurableApplicationContext context = app.run(args);

		startTemporalWorker(context);
	}

	private static void startTemporalWorker(ConfigurableApplicationContext context) {
		WorkflowClient client = context.getBean(WorkflowClient.class);
		OrderActivityImpl activity = context.getBean(OrderActivityImpl.class);

		WorkerFactory factory = WorkerFactory.newInstance(client);
		Worker worker = factory.newWorker(TASK_QUEUE);

		worker.registerWorkflowImplementationTypes(OrderWorkflowImpl.class);
		worker.registerActivitiesImplementations(activity);

		factory.start();
		log.info("Temporal Worker 已启动，监听任务队列：{}", TASK_QUEUE);
	}

}
