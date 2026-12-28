package org.asura.okhttp.util;

import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.core.io.ClassPathResource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.KeyManagementException;
import java.security.KeyStore;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

/**
 * {@link OkHttpClientUtil} 的纯单元测试：只验证实例复用与超时/连接池配置，不发任何网络请求。
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OkHttpClientUtilTest {

    @Test
    void httpClientIsSingleton() {
        OkHttpClient first = OkHttpClientUtil.getHttpClient();
        OkHttpClient second = OkHttpClientUtil.getHttpClient();
        assertNotNull(first, "getHttpClient 不能返回 null：调用方一路 .newCall() 才发现就晚了");
        assertSame(first, second, "工具类方法注释承诺同一个实例，不能每次新建");
    }

    @Test
    void httpClientHasConfiguredTimeouts() {
        OkHttpClient client = OkHttpClientUtil.getHttpClient();
        assertEquals(60_000, client.connectTimeoutMillis());
        assertEquals(100_000, client.readTimeoutMillis());
        assertEquals(60_000, client.writeTimeoutMillis());
    }

    @Test
    void httpClientUsesConfiguredConnectionPool() throws Exception {
        // 原来这里是 assertEquals(100, connectionCount() + 100)——恒等式，删掉实现也照样绿。
        // 连接池的最大空闲数与保活时间是 private 字段，OkHttp 没有公开 getter，只能反射读；
        // 读不到就说明 OkHttp 内部结构变了，让测试红在"结构变了"而不是悄悄放过。
        ConnectionPool pool = OkHttpClientUtil.getHttpClient().connectionPool();
        Field delegateField = ConnectionPool.class.getDeclaredField("delegate");
        delegateField.setAccessible(true);
        Object realPool = delegateField.get(pool);

        Field maxIdle = realPool.getClass().getDeclaredField("maxIdleConnections");
        maxIdle.setAccessible(true);
        Field keepAlive = realPool.getClass().getDeclaredField("keepAliveDurationNs");
        keepAlive.setAccessible(true);

        assertEquals(100, maxIdle.getInt(realPool), "最大空闲连接数");
        assertEquals(TimeUnit.MINUTES.toNanos(5), keepAlive.getLong(realPool), "空闲连接保活 5 分钟");
    }

    @Test
    void connectionPoolIsNotSharedBetweenHttpAndHttpsClients() throws Exception {
        // 两个客户端各自 build 一次、各自 new 一个池：写错成共享时，
        // 一边的 evictAll 会把另一边的长连接一起踢掉
        assertNotSame(OkHttpClientUtil.getHttpClient().connectionPool(),
                OkHttpClientUtil.getHttpsClient().connectionPool());
    }

    @Test
    void httpsClientSkipsCertificateValidation() throws Exception {
        OkHttpClient client = OkHttpClientUtil.getHttpsClient();
        assertSame(client, OkHttpClientUtil.getHttpsClient(), "HTTPS 客户端也应当是单例");
        assertNotNull(client.sslSocketFactory(), "应当换上自定义 SSL 工厂");
        assertNotNull(client.hostnameVerifier(), "不校验 CA 时应设置 hostnameVerifier 跳过域名匹配");
        // 与明文 HTTP 客户端的默认 SSL 工厂不是同一个，说明确实替换过
        assertNotSame(OkHttpClientUtil.getHttpClient().sslSocketFactory(), client.sslSocketFactory());
    }

    @Test
    @Order(1)
    void httpsClientWithCaRequiresCertificateAndAlias() {
        assertThrows(RuntimeException.class, () -> OkHttpClientUtil.getHttpsClient(null, "alias"));
        assertThrows(RuntimeException.class, () -> OkHttpClientUtil.getHttpsClient(InputStream.nullInputStream(), null));
    }

    @Test
    @Order(2)
    void httpsClientWithRealCaBuildsVerifyClient() throws Exception {
        OkHttpClient client = verifyCaClient("client/ds.crt", "asura-test");

        assertNotNull(client.sslSocketFactory(), "校验证书的客户端要换上装了 CA 的 SSL 工厂");
        // 同一张证书再来一次：应当复用，别每次握手都重建 SSLContext
        assertSame(client, verifyCaClient("client/ds.crt", "asura-test"), "同一张 CA、同一个别名应当复用同一个实例");
        // 校验 CA 的客户端不应把 hostname 校验关掉
        assertNotNull(client.hostnameVerifier(), "校验证书的客户端必须保留默认 hostname 校验");
    }

    @Test
    @DisplayName("换一张 CA 必须拿到另一个客户端，否则第二个 CA 被静默丢弃")
    void differentCaGetsItsOwnClient() throws Exception {
        // 原实现把"校验证书"的客户端也做成无键静态单例：先装 ds.crt 建好实例，
        // 再用 other-ca.crt 调用时直接返回第一个实例 —— 传入的 CA 被丢掉。
        // 后果不是"多一次握手失败"那么简单：本该只信任 other-ca 的调用，
        // 实际拿 ds.crt 去验链，信任集合与调用方声明的不一致。
        OkHttpClient ds = verifyCaClient("client/ds.crt", "ds");
        OkHttpClient other = verifyCaClient("client/other-ca.crt", "other-ca");

        assertNotSame(ds, other, "两台不同 CA 的客户端被合成了一个");
        assertNotSame(ds.sslSocketFactory(), other.sslSocketFactory(), "SSL 工厂跟着 CA 走，不能共享");
    }

    @Test
    @DisplayName("CA 与别名先校验，再查缓存——缓存命中不能把参数校验吞掉")
    void caArgumentsAreValidatedBeforeCacheLookup() throws Exception {
        verifyCaClient("client/ds.crt", "asura-test");

        assertThrows(RuntimeException.class, () -> OkHttpClientUtil.getHttpsClient(null, "asura-test"),
                "缓存已建好时传 null 证书也要报错，不能悄悄返回旧实例");
        assertThrows(RuntimeException.class, () -> OkHttpClientUtil.getHttpsClient(InputStream.nullInputStream(), "asura-test"),
                "空证书要报错");
        assertThrows(RuntimeException.class, () -> OkHttpClientUtil.getHttpsClient(
                new ClassPathResource("client/ds.crt").getInputStream(), " "),
                "空白别名要报错");
    }

    @Test
    @Order(4)
    @SuppressWarnings("unchecked")
    void trustAllTrustManagerAcceptsAnything() throws Exception {
        OkHttpClientUtil.getHttpsClient();

        Field field = OkHttpClientUtil.class.getDeclaredField("trustManager");
        field.setAccessible(true);
        TrustManager manager = (TrustManager) field.get(null);
        javax.net.ssl.X509TrustManager x509 = (javax.net.ssl.X509TrustManager) manager;

        // 这两个方法体是空的，作用就是"什么都不校验"——调用不抛即符合预期
        x509.checkClientTrusted(null, "RSA");
        x509.checkServerTrusted(null, "RSA");
        X509Certificate[] issuers = x509.getAcceptedIssuers();
        assertNotNull(issuers);
        assertEquals(0, issuers.length, "不信任任何 CA，返回空数组而不是 null");
    }

    @Test
    @DisplayName("TrustManager 结果不是「唯一一个 X509」时立刻报错，别等到 SSLContext.init 才炸")
    void requireSingleX509TrustManagerRejectsUnexpected() throws Exception {
        X509TrustManager x509 = OkHttpClientUtil.requireSingleX509TrustManager(
                new TrustManager[]{newTrustAllManager()});
        assertNotNull(x509);

        org.junit.jupiter.api.function.Executable none = () -> OkHttpClientUtil.requireSingleX509TrustManager(new TrustManager[0]);
        org.junit.jupiter.api.function.Executable two = () -> OkHttpClientUtil.requireSingleX509TrustManager(
                new TrustManager[]{x509, x509});
        org.junit.jupiter.api.function.Executable wrongType = () -> OkHttpClientUtil.requireSingleX509TrustManager(
                new TrustManager[]{new TrustManager() {}});
        org.junit.jupiter.api.function.Executable nil = () -> OkHttpClientUtil.requireSingleX509TrustManager(null);

        assertThrows(IllegalStateException.class, none);
        assertThrows(IllegalStateException.class, two);
        assertThrows(IllegalStateException.class, wrongType);
        assertThrows(IllegalStateException.class, nil);

        try {
            two.execute();
        } catch (Throwable e) {
            assertTrue(e.getMessage().contains("Unexpected default trust managers"), "报错要带上实际拿到的数组：" + e.getMessage());
        }
    }

    @BeforeEach
    @AfterEach
    void resetStatics() throws Exception {
        // 这几个字段是静态单例：不重置的话，一个测试建好的客户端会"顺带"满足下一个测试，
        // 断言就变成在测上一个测试的产物。变异测试尤其怕这个——某个变异体的测试跑起来时，
        // 静态字段已经被前一个变异体填过，initHttpClient() 那行压根不执行，于是"改了也不红"。
        setStatic("httpClient", null);
        setStatic("httpsClient", null);
        setStatic("sslSocketFactory", null);
        setStatic("trustManager", null);
        verifyCaCache().clear();
    }

    private static void setStatic(String name, Object value) throws Exception {
        Field field = OkHttpClientUtil.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    @Test
    @DisplayName("证书真的进了仓库：别名能查到、证书是 X509——装不上就变成信任 JDK 默认那一堆 CA")
    void keyStoreHoldsExactlyTheGivenCertificate() throws Exception {
        try (InputStream ca = new ClassPathResource("client/ds.crt").getInputStream()) {
            KeyStore keyStore = OkHttpClientUtil.getKeyStore(ca, "ds");

            assertEquals(1, keyStore.size(), "仓库里只该有调用方给的那一张证书");
            assertTrue(keyStore.containsAlias("ds"), "别名必须用调用方传的那个");
            assertTrue(keyStore.getCertificate("ds") instanceof X509Certificate, "存进去的要是 X509 证书本身");
        }
    }

    /**
     * SHA-256 是 JDK 必须支持的算法，正常 JRE 上 {@code getInstance} 不会失败，这条 catch 在真机上永远走不到。
     * 把取用口子换成"抛异常"再走一遍，验证的是**兜底行为**：包成 {@code IllegalStateException}、文案说明原因、
     * 原始异常留成 cause（否则排查时看不出是 JRE 被裁剪）。
     */
    @Test
    @DisplayName("SHA-256 取不到时包成 IllegalStateException 并保留 cause")
    void fingerprintWrapsMissingSha256() throws Exception {
        NoSuchAlgorithmException cause = new NoSuchAlgorithmException("SHA-256 not available");

        try (MockedStatic<OkHttpClientUtil> util = mockStatic(OkHttpClientUtil.class, CALLS_REAL_METHODS)) {
            util.when(OkHttpClientUtil::newSha256Digest).thenThrow(cause);

            IllegalStateException error = assertThrows(IllegalStateException.class,
                    () -> OkHttpClientUtil.fingerprint(new byte[]{1, 2, 3}));
            assertEquals("SHA-256 not available", error.getMessage());
            assertSame(cause, error.getCause(), "原始 NoSuchAlgorithmException 必须作为 cause 保留");
        }
    }

    /**
     * 同理：{@code SSLContext.getInstance / init} 在正常 JDK 上不该失败，这条多异常合并的 catch 也走不到。
     * 换成抛 {@code KeyManagementException}，验证"初始化校验 CA 的 SSLContext 失败"这层包装。
     */
    @Test
    @DisplayName("建 TLS 上下文失败要包成 IllegalStateException 并保留 cause")
    void tlsContextFailureIsWrapped() throws Exception {
        KeyManagementException cause = new KeyManagementException("init 失败");

        try (MockedStatic<OkHttpClientUtil> util = mockStatic(OkHttpClientUtil.class, CALLS_REAL_METHODS)) {
            util.when(() -> OkHttpClientUtil.newTlsContext(any(TrustManager.class))).thenThrow(cause);

            IllegalStateException error = assertThrows(IllegalStateException.class,
                    () -> verifyCaClient("client/ds.crt", "tls-failure"));
            assertEquals("初始化校验 CA 的 SSLContext 失败", error.getMessage());
            assertSame(cause, error.getCause());
        }
    }

    private static OkHttpClient verifyCaClient(String classpathLocation, String alias) throws Exception {
        try (InputStream ca = new ClassPathResource(classpathLocation).getInputStream()) {
            return OkHttpClientUtil.getHttpsClient(ca, alias);
        }
    }
        @Test
    @DisplayName("不校验 CA 时 hostnameVerifier 恒 true，否则\"关掉证书校验\"在域名不匹配时照样失败")
    void trustAllClientAcceptsAnyHostname() throws Exception {
        // lambda 的方法体只有一行（`-> true`），不真正调一次就永远不算被覆盖——
        // 而它的意义恰恰是"调用时返回什么"，只看"设没设 verifier"证明不了。
        assertTrue(OkHttpClientUtil.getHttpsClient().hostnameVerifier().verify("any.host.example.com", null));
    }

    @Test
    @DisplayName("读 CA 流失败要包装成 IllegalArgumentException，别把 IOException 直接抛给调用方")
    void readFailureIsWrapped() {
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("磁盘已拔出");
            }
        };

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> OkHttpClientUtil.getHttpsClient(broken, "asura-test"));
        assertEquals("读取 CA 证书失败", error.getMessage());
        assertTrue(error.getCause() instanceof IOException, "原始 IOException 要作为 cause 保留，否则排查时丢了现场");
    }

    @Test
    @DisplayName("给了非空但不是证书的字节：CertificateException 原样抛出，说清是\"证书不合法\"")
    void garbageBytesSurfaceAsCertificateException() {
        InputStream garbage = new ByteArrayInputStream("这不是证书".getBytes(StandardCharsets.UTF_8));

        // 这个分支存在的理由就是"调用方传了坏证书要能一眼看出来"：
        // 包成 IllegalStateException 的话，调用方会以为是工具类初始化失败，去查 TLS 配置
        assertThrows(CertificateException.class, () -> OkHttpClientUtil.getHttpsClient(garbage, "asura-test"));
    }

    @Test
    @DisplayName("并发首次调用同一张 CA：只建一个客户端，其余复用——否则每线程泄漏一个连接池和线程池")
    void concurrentFirstCallsShareOneClient() throws Exception {
        verifyCaCache().clear();
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<OkHttpClient>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return verifyCaClient("client/ds.crt", "asura-test");
                }));
            }
            start.countDown();

            Set<OkHttpClient> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Future<OkHttpClient> future : futures) {
                distinct.add(future.get(30, TimeUnit.SECONDS));
            }
            assertEquals(1, distinct.size(), "同一张 CA 被建成了 " + distinct.size() + " 个客户端");
            assertEquals(1, verifyCaCache().size(), "缓存里应当只有一条，残留的条目就是泄漏的连接池");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("等锁的线程复用别人刚建好的实例（双重检查的第二道），不再建第二个")
    void secondCheckReusesClientBuiltWhileWaitingForLock() throws Exception {
        // 这条必须把调用顺序"摆"出来，不能靠 16 个线程抢：CI 的 2 核 runner 上线程是一条条跑的，
        // 等锁的线程根本没机会走到第二道检查，`return raced` 改成 `return null` 也就杀不掉
        // （run 51727258826 就是这么漏的：本机 98.6%，runner 97.3%）。
        // 做法：主线程先占住同一把锁 → 起线程 → 等它真的 BLOCKED（说明外层查询已确认未命中）
        // → 主线程在锁内（可重入）把缓存填上 → 放锁，等锁的线程进同步块时必定命中第二道检查。
        java.util.Map<String, OkHttpClient> cache = verifyCaCache();
        cache.clear();

        java.util.concurrent.atomic.AtomicReference<OkHttpClient> workerResult =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<Throwable> workerError =
                new java.util.concurrent.atomic.AtomicReference<>();
        CountDownLatch workerAboutToCall = new CountDownLatch(1);
        Thread worker = new Thread(() -> {
            workerAboutToCall.countDown();
            try {
                workerResult.set(verifyCaClient("client/ds.crt", "asura-test"));
            } catch (Throwable t) {
                workerError.set(t);
            }
        }, "second-check-worker");

        OkHttpClient winner;
        synchronized (cache) {
            worker.start();
            assertTrue(workerAboutToCall.await(30, TimeUnit.SECONDS), "worker 没起来");
            awaitBlockedOnLock(worker);
            assertTrue(cache.isEmpty(), "worker 卡在锁上时，缓存必须还是空的（外层查询确实未命中）");
            winner = verifyCaClient("client/ds.crt", "asura-test");
            assertEquals(1, cache.size(), "锁内应当只建一个客户端");
        }
        worker.join(TimeUnit.SECONDS.toMillis(30));

        assertNull(workerError.get(), "worker 抛异常了: " + workerError.get());
        assertSame(winner, workerResult.get(), "等锁的线程必须复用已建好的那个客户端，而不是再建一个或返回 null");
        assertEquals(1, cache.size(), "复用之后缓存里仍只有一条");
    }

    private static void awaitBlockedOnLock(Thread worker) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            if (worker.getState() == Thread.State.BLOCKED) {
                return;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("worker 没有进入 BLOCKED（没走到同步块），当前状态: " + worker.getState());
    }

    @SuppressWarnings("unchecked")
    private static java.util.Map<String, OkHttpClient> verifyCaCache() throws Exception {
        Field field = OkHttpClientUtil.class.getDeclaredField("VERIFY_CA_CLIENTS");
        field.setAccessible(true);
        return (java.util.Map<String, OkHttpClient>) field.get(null);
    }

    private static X509TrustManager newTrustAllManager() {
        return new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
    }
}
