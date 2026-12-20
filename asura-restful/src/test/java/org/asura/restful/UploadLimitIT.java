package org.asura.restful;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

/**
 * 上传大小上限的端到端用例。
 *
 * <p>单独一个类，是因为要把 {@code max-file-size} 压到 1KB：发一个 4KB 文件就能触发
 * {@code MaxUploadSizeExceededException}，不必真造 11MB 的请求体。
 *
 * <p>为什么不用共享的 {@link TestRestTemplate}：它底层的 JDK HttpClient 对 multipart 会走
 * chunked 编码，服务端读到上限就拒绝、连接被重置，客户端只能看到 I/O error 而不是 413。
 * 这里换成 {@link SimpleClientHttpRequestFactory}，请求体先缓冲再带定长 Content-Length 发出，
 * 才能稳定读到服务端的响应。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.servlet.multipart.max-file-size=1KB",
        "spring.servlet.multipart.max-request-size=2KB"})
@AutoConfigureTestRestTemplate
class UploadLimitIT {

    @Autowired
    private TestRestTemplate restTemplate;

    private final RestTemplate fixedLength = new RestTemplate(new SimpleClientHttpRequestFactory());

    @Test
    @DisplayName("超过 max-file-size 返回 413（整改前落到兜底分支变 500）")
    void oversizedUploadReturns413() {
        ResponseEntity<String> response = upload(new byte[4 * 1024]);

        assertThat(response.getStatusCode().value()).isEqualTo(413);
        assertThat(response.getBody()).contains("\"code\":413").contains("上传文件超过大小限制");
    }

    @Test
    @DisplayName("上限之内的文件照常 200，上限只拦超出的")
    void uploadWithinLimitStillWorks() {
        ResponseEntity<String> response = upload("hello".getBytes());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("文件上传成功");
    }

    private ResponseEntity<String> upload(byte[] content) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return "payload.bin";
            }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        try {
            return fixedLength.postForEntity(
                    restTemplate.getRootUri() + "/upload", new HttpEntity<>(form, headers), String.class);
        } catch (HttpStatusCodeException e) {
            // RestTemplate 默认把 4xx 当异常抛；这里要看的就是 413 的 body
            return ResponseEntity.status(e.getStatusCode()).body(e.getResponseBodyAsString());
        }
    }
}
