package org.asura.redisson.remote;

import org.asura.redisson.interfaces.HelloService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;

/**
 * 远程服务的服务端实现：真正执行调用的是注册了这个 Bean 的实例。
 */
@Service
public class HelloServiceImpl implements HelloService {

    private static final Logger log = LoggerFactory.getLogger(HelloServiceImpl.class);

    @Override
    public String hello(Map<String, Object> params) {
        String name = params == null ? "unknown" : String.valueOf(params.getOrDefault("name", "unknown"));
        log.info("处理远程调用 name={}", name);
        return "hello " + name + " @ " + Instant.now();
    }
}