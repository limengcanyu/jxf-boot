package org.asura.redisson.interfaces;

import org.asura.redisson.interfaces.dto.HelloReply;
import org.asura.redisson.interfaces.dto.HelloRequest;

/**
 * Redisson 远程服务（RemoteService）的调用契约。
 *
 * <p><b>为什么单独一个模块</b>：远程服务靠"两端共享同一个接口"来对齐方法签名。
 * 调用方需要这个接口，但<b>绝不应该</b>为了拿接口而把服务端实现、它的领域模型、它的依赖一起引进来——
 * 那等于把两个服务编译期绑死。所以接口和 DTO 单独成模块，两端都只依赖它。</p>
 *
 * <p>契约约束（都是踩过的坑，写在这里比写在文档里更近）：</p>
 * <ul>
 *   <li>只能是<b>接口</b>，Redisson 用动态代理调它；不能是类，也不支持 default 方法当远程入口。</li>
 *   <li>参数与返回值必须能被配置的 codec 处理。当前用 {@code JsonJacksonCodec}，所以：
 *       参数要有无参构造或为 record，时间类型要求服务端给 codec 装 {@code JavaTimeModule}。</li>
 *   <li>不要出现服务端特有的类型（JPA 实体、MyBatis 实体）。DTO 就是 DTO。</li>
 *   <li>方法要能重复执行。Redisson 不保证"恰好执行一次"：调用方等不到响应会重发，
 *       服务端可能已经执行过。写操作要自己做幂等（用业务唯一键或请求 id 去重）。</li>
 * </ul>
 *
 * <p>能力边界：远程服务借 Redis 做请求队列，<b>没有</b>服务发现、负载均衡策略、熔断与超时重试的完整语义，
 * 适合"跨实例调几个内部方法"，不适合替代 HTTP/RPC。Redis 挂了两端全断。</p>
 */
public interface HelloService {

    /**
     * 返回一段打招呼文本，用于验证远程调用链路通不通、被哪个实例执行。
     *
     * @param request 称呼与重复次数
     * @return 文本 + 执行实例 + 服务端时刻
     * @throws IllegalArgumentException 参数越界（会在服务端抛出，客户端收到的是一次远程异常）
     */
    HelloReply hello(HelloRequest request);

    /**
     * 服务端存活探测：返回服务端当前时刻的毫秒值，客户端可用它粗算时钟偏差。
     *
     * <p>返回 {@code long} 而不是 {@link HelloReply}：远程调用对基本类型友好，
     * 小接口没必要为了一次探测再定义一个 DTO。</p>
     *
     * @return 服务端 {@link System#currentTimeMillis()} 的返回值
     */
    long ping();
}
