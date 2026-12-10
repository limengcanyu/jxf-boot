package org.asura.redisson.remote;

import org.asura.redisson.interfaces.HelloService;
import org.asura.redisson.interfaces.dto.HelloReply;
import org.asura.redisson.interfaces.dto.HelloRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * 远程服务的服务端实现：真正执行调用的是注册了这个 Bean 的实例。
 *
 * <p>它只依赖接口模块里的 DTO，不引用任何 {@code web}、{@code cache} 之类的东西——
 * 换成另一个进程实现同样的 {@link HelloService}，调用方不用改一行。</p>
 */
@Service
public class HelloServiceImpl implements HelloService {

    private static final Logger log = LoggerFactory.getLogger(HelloServiceImpl.class);

    /** 实例标识，多实例部署时用它区分"这次请求被谁接走了"。 */
    private final String instanceId;

    public HelloServiceImpl(@Value("${asura.redisson.instance-id:local}") String instanceId) {
        this.instanceId = instanceId;
    }

    @Override
    public HelloReply hello(HelloRequest request) {
        // 到这里参数已经被 HelloRequest 的紧凑构造器校验过；客户端传 null 时 Redisson 会直接抛远程异常
        log.info("处理远程调用 name={} repeat={}", request.name(), request.repeat());
        String text = ("hello " + request.name() + " ").repeat(request.repeat()).strip();
        return new HelloReply(text, instanceId, Instant.now());
    }

    @Override
    public long ping() {
        return System.currentTimeMillis();
    }
}
