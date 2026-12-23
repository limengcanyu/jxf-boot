package org.asura.camunda;

import org.camunda.bpm.engine.ManagementService;
import org.camunda.bpm.engine.runtime.Job;
import org.asura.camunda.testsupport.AbstractCamundaIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP 层端到端测试：真起 Tomcat，真发请求。
 *
 * <p>为什么需要这一层：{@link LeaveApprovalFlowIT} 直接注入 service 调方法，不经过容器，
 * 于是安全链（认证方式、401 与 302 的区别、{@code /error} 的放行）和"异常到状态码"的映射
 * 一条都没被验证到。实测中这三处同时出过问题，而 8 条 service 层用例全绿。
 *
 * <p>每个 IT 类一个独立 MySQL 库（见 {@link AbstractCamundaIT}），避免 Camunda 建表与 JPA 重建表互相拆台。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "camunda.bpm.job-execution.enabled=false"
        })
@ActiveProfiles("dev")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class HttpApiIT extends AbstractCamundaIT {

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private static final Pattern TASK_ID = Pattern.compile("\"id\":\"([^\"]+)\"");
    private static final Pattern STRING_FIELD = Pattern.compile("\"%s\":\"([^\"]+)\"");

    @LocalServerPort
    private int port;

    /**
     * 唯一一处不经过 HTTP 的调用：流程末尾的「通过通知」节点是 asyncBefore，
     * 本测试关掉了 job executor，必须显式推进作业，流程才会走到 endEvent 并回写单据状态。
     */
    @Autowired
    private ManagementService managementService;

    @Test
    @DisplayName("不带凭据访问接口：401，而不是 302 跳登录页")
    void missingCredentialsReturns401() {
        HttpResponse<String> res = call("GET", "/api/definitions", null, null, null);

        assertThat(res.statusCode()).isEqualTo(401);
        assertThat(res.headers().firstValue("WWW-Authenticate").orElse(""))
                .startsWith("Basic realm=\"asura-camunda\"");
        assertThat(res.headers().firstValue("location")).isEmpty();
    }

    @Test
    @DisplayName("密码错误：401，且不创建会话、不重定向")
    void wrongPasswordReturns401() {
        HttpResponse<String> res = call("GET", "/api/definitions", "admin", "wrong-password", null);

        assertThat(res.statusCode()).isEqualTo(401);
        assertThat(res.headers().firstValue("location")).isEmpty();
        assertThat(res.headers().firstValue("set-cookie")).isEmpty();
    }

    @Test
    @DisplayName("示例账号 admin/pass123 能登录，两个流程定义都已自动部署")
    void validCredentialsListDefinitions() {
        HttpResponse<String> res = call("GET", "/api/definitions", "admin", "pass123", null);

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.body()).contains("leaveApproval").contains("orderProcess");
    }

    @Test
    @DisplayName("不存在的路径：404 且形状与业务错误一致（WF-404-000），而不是被错误页改写成 302")
    void unknownPathReturns404() {
        HttpResponse<String> res = call("GET", "/api/no-such-endpoint", "admin", "pass123", null);

        assertThat(res.statusCode()).isEqualTo(404);
        assertThat(res.headers().firstValue("location")).isEmpty();
        // 早先这条只验状态码：状态码确实是 404，响应体却是 Boot 默认的
        // {timestamp,status,error,path}，前端要写两套解析
        assertThat(res.body()).contains("WF-404-000").contains("/api/no-such-endpoint");
    }

    @Test
    @DisplayName("方法不支持：405 且形状与业务错误一致（WF-405-001）")
    void wrongMethodReturns405() {
        HttpResponse<String> res = call("POST", "/api/definitions/leaveApproval/latest", "admin", "pass123", null);

        assertThat(res.statusCode()).isEqualTo(405);
        assertThat(res.body()).contains("WF-405-001").contains("POST");
    }

    @Test
    @DisplayName("Content-Type 不支持：415，而不是 500「系统繁忙」")
    void wrongContentTypeReturns415() {
        HttpResponse<String> res = callWithContentType(
                "POST", "/api/tasks/no-such-task/complete", "admin", "pass123", "hi", "text/plain");

        assertThat(res.statusCode()).isEqualTo(415);
        assertThat(res.body()).contains("WF-415-001").contains("text/plain");
    }

    @Test
    @DisplayName("少传必填参数：400 且点名参数，不是 500「系统繁忙」")
    void missingRequiredParamReturns400() {
        HttpResponse<String> res = call("GET", "/api/history/statistics/duration", "admin", "pass123", null);

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.body()).contains("WF-400-001").contains("definitionKey");
    }

    @Test
    @DisplayName("参数类型不匹配：400 且点名参数")
    void badParamTypeReturns400() {
        HttpResponse<String> res = call("GET", "/api/tasks?page=abc", "admin", "pass123", null);

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.body()).contains("WF-400-001").contains("page");
    }

    @Test
    @DisplayName("请求体不是合法 JSON：400，且不回包名与 byte offset")
    void malformedJsonReturns400WithoutInternals() {
        HttpResponse<String> res = call("POST", "/api/leave", "admin", "pass123", "{\"businessKey\": ");

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.body()).contains("WF-400-001");
        assertThat(res.body()).doesNotContain("org.asura").doesNotContain("byte offset");
    }

    @Test
    @DisplayName("挂起不存在的实例：404，而不是引擎静默成功后的 200")
    void missingInstanceIsNotFound() {
        HttpResponse<String> res = call("PUT", "/api/instances/no-such-instance/suspend", "admin", "pass123", null);

        assertThat(res.statusCode()).isEqualTo(404);
        assertThat(res.body()).contains("WF-404-002");
    }

    @Test
    @DisplayName("挂起不存在的流程定义：404，不把引擎异常漏成 500")
    void missingDefinitionIsNotFound() {
        HttpResponse<String> res = call("PUT", "/api/definitions/no-such-definition/suspend", "admin", "pass123", null);

        assertThat(res.statusCode()).isEqualTo(404);
        assertThat(res.body()).contains("WF-404-001");
    }

    @Test
    @DisplayName("签收不存在的任务：404 且点明任务，而不是 500「系统繁忙」")
    void missingTaskIsNotFound() {
        HttpResponse<String> res = call("POST", "/api/tasks/no-such-task/claim?userId=manager", "admin", "pass123", null);

        assertThat(res.statusCode()).isEqualTo(404);
        assertThat(res.body()).contains("WF-404-003");
    }

    @Test
    @DisplayName("同一 businessKey 重复提交：返回同一流程实例，idempotent 由 false 变 true")
    void repeatedSubmitReturnsSameInstance() {
        String businessKey = "HTTP-IDEM-" + UUID.randomUUID();
        String body = """
                {"businessKey":"%s","applicant":"张三","leaveDays":2,"reason":"年假"}
                """.formatted(businessKey);

        HttpResponse<String> first = call("POST", "/api/leave", "admin", "pass123", body);
        HttpResponse<String> second = call("POST", "/api/leave", "admin", "pass123", body);

        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.body()).contains("\"idempotent\":false");
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(second.body()).contains("\"idempotent\":true");
        assertThat(field(second.body(), "processInstanceId"))
                .isEqualTo(field(first.body(), "processInstanceId"));
    }

    @Test
    @DisplayName("5 天请假走完 HTTP 全链路：确认申请 → 经理 → 总监 → 单据 APPROVED")
    void fullLeaveChainOverHttpEndsApproved() {
        String businessKey = "HTTP-CHAIN-" + UUID.randomUUID();
        String body = """
                {"businessKey":"%s","applicant":"张三","leaveDays":5,"reason":"年假"}
                """.formatted(businessKey);

        HttpResponse<String> submit = call("POST", "/api/leave", "admin", "pass123", body);
        assertThat(submit.statusCode()).isEqualTo(200);
        String instanceId = field(submit.body(), "processInstanceId");
        assertThat(instanceId).isNotBlank();

        // 第一步是申请人自己的「确认申请」（assignee = applicant），不是经理审批
        String submitTask = firstTaskId("/api/tasks?assignee=" + encode("张三"));
        assertThat(completeTask(submitTask, "{\"comment\":\"确认无误\"}").statusCode()).isEqualTo(200);

        // 经理审批：候选组 managers，必须先 claim 才能 complete
        String managerTask = firstTaskId("/api/tasks?candidateGroup=managers");
        assertThat(claim(managerTask, "manager").statusCode()).isEqualTo(200);
        String approve = "{\"variables\":{\"approved\":true},\"comment\":\"同意\"}";
        assertThat(completeTask(managerTask, approve).statusCode()).isEqualTo(200);

        // 5 天要再走一级总监
        String directorTask = firstTaskId("/api/tasks?candidateGroup=directors");
        assertThat(completeTask(directorTask, approve).statusCode()).isEqualTo(200);

        // 通知节点是异步作业，关掉执行器后需手动推进；其余断言仍然全部走 HTTP
        executePendingJobs(instanceId);

        HttpResponse<String> detail = call("GET", "/api/leave/" + businessKey, "admin", "pass123", null);
        assertThat(detail.statusCode()).isEqualTo(200);
        assertThat(detail.body()).contains("\"status\":\"APPROVED\"").contains(instanceId);
    }

    @Test
    @DisplayName("流程定义按名字过滤：% 与 _ 是字面量，不能把全部定义当命中")
    void definitionNameWildcardIsLiteral() {
        HttpResponse<String> all = call("GET", "/api/definitions", "admin", "pass123", null);
        assertThat(all.statusCode()).isEqualTo(200);
        assertThat(all.body()).doesNotContain("\"total\":0");

        HttpResponse<String> percent = call("GET", "/api/definitions?name=%25", "admin", "pass123", null);
        assertThat(percent.statusCode()).isEqualTo(200);
        assertThat(percent.body()).contains("\"total\":0");

        HttpResponse<String> underscore = call("GET", "/api/definitions?name=_", "admin", "pass123", null);
        assertThat(underscore.statusCode()).isEqualTo(200);
        assertThat(underscore.body()).contains("\"total\":0");
    }

    @Test
    @DisplayName("签收时 userId 为空：400 WF-400-001，任务保持未签收（空串会把任务签给\"没人\"并锁死）")
    void claimBlankUserIdIsBadRequest() {
        String taskId = newManagerTask("HTTP-CLAIM-BLANK-" + UUID.randomUUID());

        HttpResponse<String> blank = claim(taskId, "");
        assertThat(blank.statusCode()).isEqualTo(400);
        assertThat(blank.body()).contains("WF-400-001").contains("userId");

        // 任务没被"签给没人"：真人随后能签收
        assertThat(claim(taskId, "manager").statusCode()).isEqualTo(200);
        HttpResponse<String> tasks = call("GET", "/api/tasks?assignee=manager&page=1&size=50", "admin", "pass123", null);
        assertThat(tasks.body()).contains(taskId);
    }

    @Test
    @DisplayName("签收时 userId 超过 255 列宽：400，不是 MySQL 的 500")
    void claimOverlongUserIdIsBadRequest() {
        String taskId = newManagerTask("HTTP-CLAIM-LONG-" + UUID.randomUUID());

        HttpResponse<String> res = claim(taskId, "u".repeat(300));

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.body()).contains("WF-400-001").contains("255");
    }

    @Test
    @DisplayName("签收时 userId 带前后空白：落库前去掉，之后按干净名字查得到")
    void paddedUserIdIsNormalized() {
        String taskId = newManagerTask("HTTP-CLAIM-PAD-" + UUID.randomUUID());

        assertThat(claim(taskId, encode("  manager  ")).statusCode()).isEqualTo(200);

        HttpResponse<String> tasks = call("GET", "/api/tasks?assignee=manager&page=1&size=50", "admin", "pass123", null);
        assertThat(tasks.body()).contains(taskId);
    }

    @Test
    @DisplayName("启动流程缺 BPMN 依赖的变量：400 并点出变量名，不是 500「系统繁忙」")
    void startWithoutRequiredVariableIsBadRequest() {
        HttpResponse<String> res = call("POST", "/api/instances", "admin", "pass123",
                "{\"processDefinitionKey\":\"leaveApproval\",\"businessKey\":\"HTTP-NOVAR-" + UUID.randomUUID() + "\"}");

        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.body()).contains("WF-400-001").contains("applicant");
    }

    // ---------------------------------------------------------------- helpers

    private HttpResponse<String> call(String method, String path, String user, String password, String json) {
        return callWithContentType(method, path, user, password, json, "application/json");
    }

    private HttpResponse<String> callWithContentType(String method, String path, String user, String password,
                                                    String body, String contentType) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", contentType);
        if (user != null) {
            String token = Base64.getEncoder()
                    .encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
            builder.header("Authorization", "Basic " + token);
        }
        builder.method(method, body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        try {
            return CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(method + " " + path + " 请求失败", e);
        }
    }

    /**
     * 起一张请假单并走掉申请人的「确认申请」，返回当前待办的经理审批任务 id。
     * 用 processInstanceId 精确定位任务，避免同一库里其它用例的待办互相干扰。
     */
    private String newManagerTask(String businessKey) {
        HttpResponse<String> start = call("POST", "/api/instances", "admin", "pass123",
                "{\"processDefinitionKey\":\"leaveApproval\",\"businessKey\":\"" + businessKey
                        + "\",\"variables\":{\"applicant\":\"zhangsan\",\"leaveDays\":1}}");
        assertThat(start.statusCode()).as("发起流程 %s", start.body()).isIn(200, 201);
        String instanceId = field(start.body(), "id");
        assertThat(instanceId).isNotBlank();

        String submitTask = firstTaskId("/api/tasks?processInstanceId=" + instanceId);
        assertThat(completeTask(submitTask, "{\"comment\":\"提交\"}").statusCode()).isEqualTo(200);
        return firstTaskId("/api/tasks?processInstanceId=" + instanceId);
    }

    private String firstTaskId(String query) {
        HttpResponse<String> res = call("GET", query, "admin", "pass123", null);
        assertThat(res.statusCode()).as("查询待办 %s", query).isEqualTo(200);
        Matcher matcher = TASK_ID.matcher(res.body());
        assertThat(matcher.find()).as("待办列表为空：%s", res.body()).isTrue();
        return matcher.group(1);
    }

    private HttpResponse<String> claim(String taskId, String userId) {
        return call("POST", "/api/tasks/" + taskId + "/claim?userId=" + userId, "admin", "pass123", null);
    }

    private void executePendingJobs(String instanceId) {
        List<Job> jobs = managementService.createJobQuery().processInstanceId(instanceId).list();
        jobs.forEach(job -> managementService.executeJob(job.getId()));
        assertThat(managementService.createJobQuery().processInstanceId(instanceId).count()).isZero();
    }

    private HttpResponse<String> completeTask(String taskId, String body) {
        return call("POST", "/api/tasks/" + taskId + "/complete", "admin", "pass123", body);
    }

    private static String field(String json, String name) {
        Matcher matcher = Pattern.compile(STRING_FIELD.pattern().formatted(name)).matcher(json);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        register(registry);
    }
}
