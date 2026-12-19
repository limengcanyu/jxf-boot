package org.asura.okhttp.controller;

import org.asura.okhttp.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * OkHttp 演示用服务端：提供几种典型请求形态，供客户端示例调用。
 *
 * <p>原实现有三处明显缺陷，都已修掉：
 * <ul>
 *   <li>{@code random.nextInt(1)} 永远返回 0，性别只会是"男"；{@code nextInt(2)} 让"座右铭"永远取不到第三条。
 *       改成 {@code nextInt(数组长度)}；</li>
 *   <li>自己 {@code new ObjectMapper()} 只是为了打一行日志，既绕开了 Spring 注入的 JSON 实现，
 *       又让日志多一次序列化开销，直接打对象即可；</li>
 *   <li>类上挂 {@code @SuppressWarnings("all")} 把所有告警一起压掉，已移除。</li>
 * </ul>
 */
@RestController
@RequestMapping("/okhttp")
public class JdController {

    private static final Logger log = LoggerFactory.getLogger(JdController.class);

    private static final String[] GENDERS = {"男", "女"};

    /** 裸文本端点的请求体上限，与 ResourceService 的读取上限保持一致。 */
    static final int MAX_RAW_BODY_BYTES = 1024 * 1024;

    private static final String[] MOTTOS = {"我是一只小小小小鸟~嗷嗷！", "蚂蚁牙黑！", "我爱她轰轰烈烈不会忘~"};

    /** 安全的随机数发生器。 */
    private final SecureRandom random = new SecureRandom();

    /** GET 带查询参数，返回一个随机填充的用户对象。 */
    @GetMapping("/get/test")
    public User getOne(@RequestParam("name") String name) {
        User user = User.builder()
                .name(name)
                .age(random.nextInt(100))
                .gender(GENDERS[random.nextInt(GENDERS.length)])
                .motto(MOTTOS[random.nextInt(MOTTOS.length)])
                .build();
        log.info("GET /okhttp/get/test 返回 {}", user);
        return user;
    }

    /** POST JSON 请求体。 */
    @PostMapping("/post/test/one")
    public String postOne(@RequestBody User user) {
        log.info("POST /okhttp/post/test/one 收到 {}", user);
        return user.toString();
    }

    /** POST 表单参数。 */
    @PostMapping("/post/test/two")
    public String postTwo(@RequestParam("platform") String platform,
                          @RequestParam(required = false) String name,
                          @RequestParam(required = false) String subject) {
        String result = platform + " ^_^ " + name + " ^_^ " + subject;
        log.info("POST /okhttp/post/test/two 返回 {}", result);
        return result;
    }

    /**
     * POST 裸文本流。
     *
     * <p>必须有长度上限：容器不会因为"请求体很大"就提前拒绝，{@code is.transferTo(buffer)} 会把调用方
     * 发来的字节原样堆进内存。以前没有上限，一个 2 GB 的 POST 就能把堆吃穿——而 multipart 端点有
     * Spring 的 {@code max-request-size} 兜着，裸流端点反而没有，是最容易被忽略的那一个。
     * 超限按 413 回，而不是把截断后的半截内容当成正常结果返回。
     */
    @PostMapping("/post/test/three")
    public String postThree(InputStream is) throws IOException {
        byte[] bytes = is.readNBytes(MAX_RAW_BODY_BYTES + 1);
        if (bytes.length > MAX_RAW_BODY_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "请求体超过 " + MAX_RAW_BODY_BYTES + " 字节上限");
        }
        String result = new String(bytes, StandardCharsets.UTF_8);
        log.info("POST /okhttp/post/test/three 收到 {} 字节", bytes.length);
        return result;
    }

    /** POST 多文件上传。 */
    @PostMapping("/post/test/four")
    public String postFour(@RequestParam("fileName") MultipartFile[] files) {
        StringBuilder sb = new StringBuilder(128);
        for (MultipartFile file : files) {
            sb.append("\nfile.getName() = ").append(file.getName())
                    .append("\nfile.getContentType() = ").append(file.getContentType())
                    .append("\nfile.getOriginalFilename() = ").append(file.getOriginalFilename())
                    .append("\nfile.getSize() = ").append(file.getSize()).append('B')
                    .append('\n');
        }
        log.info("POST /okhttp/post/test/four 收到 {} 个文件", files.length);
        return sb.toString();
    }
}
