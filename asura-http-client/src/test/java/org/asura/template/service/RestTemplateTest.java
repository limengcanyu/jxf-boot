package org.asura.template.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.Map;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                // 主配置里给整个应用开了 HTTPS + 自签证书（classpath:server/dsstore.p12）。
                // TestRestTemplate 默认受 JDK 信任库约束，不接受自签证书，会报
                // PKIX path building failed。测试只关心请求/响应语义，这里关掉 SSL 走明文。
                "server.ssl.enabled=false"
        })
@AutoConfigureTestRestTemplate
public class RestTemplateTest {
    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    public void test() {
        String url = "/template/getRequestParam?id={id}" ; // 请求参数占位符

        Map<String, Object> uriVariables = new HashMap<>(); // 请求参数
        uriVariables.put("id", 1);

        Map map = restTemplate.getForObject(url, Map.class, uriVariables);
        System.out.println(map);
    }

    @Test
    public void getRequestParamBody() {
        String url = "/template/getRequestParamBody?id={id}" ; // 请求参数占位符

        Map<String, Object> uriVariables = new HashMap<>(); // 请求参数
        uriVariables.put("id", 1);

        Map<String, Object> request = new HashMap<>(); // 请求body
        request.put("name", "alita");
        request.put("age", 300);

        Map map = restTemplate.postForObject(url, request, Map.class, uriVariables);
        System.out.println(map);
    }

    @Test
    public void postForEntity() {
        String url = "/template/getRequestParamBody?id={id}" ; // 请求参数占位符

        Map<String, Object> uriVariables = new HashMap<>(); // 请求参数
        uriVariables.put("id", 1);

        Map<String, Object> request = new HashMap<>(); // 请求body
        request.put("name", "alita");
        request.put("age", 300);

        ResponseEntity<Map> responseEntity = restTemplate.postForEntity(url, request, Map.class, uriVariables);
        System.out.println(responseEntity);
    }
}
