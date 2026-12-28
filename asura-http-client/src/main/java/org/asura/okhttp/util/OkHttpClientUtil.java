package org.asura.okhttp.util;

import lombok.extern.slf4j.Slf4j;
import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;

import javax.net.ssl.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;


/**
 * OkHttpClient工具类
 * <p>
 * 注: OkHttp官方文档并不建议我们创建多个OkHttpClient，建议使用同一个实例; 所以此工具类采取单例模式
 * <p>
 * 注: 此工具类主要功能是 封装了 获取HTTP、HTTPS(不需验证CA)、HTTPS(需验证CA)请求客户端的实例,
 * 对此客户端的属性设置的比较少，只设置了 【连接超时时间】、【读超时时间】、【写超时时间】、【连接池】，
 * 可根据自己的实际项目情况， 灵活设置这些属性的属性值，还可以添加其它的属性设置
 * <p>
 * 注: 三个 getter 都是 {@code synchronized} 方法，不再用双重检查锁。原来的写法是
 * {@code if (x == null) synchronized (...) { if (x == null) init(); }}，而 {@code httpClient} 等字段
 * 没有 {@code volatile}——按 Java 内存模型，双重检查锁必须给字段加 {@code volatile}，否则别的线程
 * 可能看到"引用已经赋值、对象还没构造完"的实例（逃逸的半成品 OkHttpClient，症状是随机的
 * {@code NullPointerException} 或错误的拦截器链）。这里初始化只发生一次、之后每次调用只做一次空判断，
 * 与一次网络往返相比锁开销可以忽略，所以选最不容易写错的 synchronized 方法。
 */
@Slf4j
public class OkHttpClientUtil {

    /**
     * HTTP实例
     * <p>
     * 确保本条指令不会因编译器的优化而省略，且要求每次直接读值
     */
    private static OkHttpClient httpClient;

    /**
     * HTTPS实例(不需要校验CA)
     * <p>
     * 确保本条指令不会因编译器的优化而省略，且要求每次直接读值
     */
    private static OkHttpClient httpsClient;

    /**
     * ssl socket工厂（不需要校验CA）
     */
    private static SSLSocketFactory sslSocketFactory = null;

    private static X509TrustManager trustManager = null;

    /**
     * HTTPS实例(需要校验CA)，按"证书指纹 + 别名"分桶。
     *
     * <p>不能像另外两个客户端那样做成无键的单例：CA 是调用方传进来的参数，
     * 不同业务访问不同服务端时用的是不同 CA。原来只有一个静态字段，
     * 第二张证书传进来时被 {@code if (x == null)} 直接挡掉、返回第一个实例——
     * 调用方声明"只信任 other-ca"，实际拿第一张 CA 去验链，信任集合和声明不一致。
     * 反过来也报错得很隐蔽：本该信任新 CA 的请求全部握手失败，报 "unable to find valid
     * certification path"，看代码却以为证书已经装了。</p>
     *
     * <p>键取证书内容的 SHA-256：同一张证书换个别名（或从不同路径读）仍复用同一客户端，
     * 换一张就必须是不同的客户端。</p>
     */
    private static final Map<String, OkHttpClient> VERIFY_CA_CLIENTS = new ConcurrentHashMap<>();

    /**
     * 超时时间等参数设置
     */
    private static final int CONNECT_TIMEOUT = 60;

    private static final int READ_TIMEOUT = 100;

    private static final int WRITE_TIMEOUT = 60;

    /**
     * 私有化构造器，只能通过方法实例化
     */
    private OkHttpClientUtil() {
    }

    /**
     * 获取http客户端
     *
     * @return OkHttpClient客户端实例
     */
    public static synchronized OkHttpClient getHttpClient() {
        if (httpClient == null) {
            initHttpClient();
        }
        return httpClient;
    }

    /**
     * 获取https客户端(不需要校验证书)
     *
     * @return OkHttpClient客户端实例
     */
    public static synchronized OkHttpClient getHttpsClient()
            throws NoSuchAlgorithmException, KeyManagementException {
        if (httpsClient == null) {
            initHttpsClient();
        }
        return httpsClient;
    }

    /**
     * 获取https客户端(需要校验证书)
     *
     * <p>同一张 CA 复用同一个客户端（连接池、线程池都是一份），换一张 CA 得到另一个客户端。
     * 参数校验在查缓存之前做：缓存已经建好时传 {@code null} 也必须报错，
     * 否则调用方会拿到一个"和自己传的证书没关系"的实例还以为在按新证书校验。</p>
     *
     * @param caInputStream CA证书(此证书应由要访问的服务端提供)
     * @param cAalias       别名
     *                      注意:别名应该是唯一的， 别名不要和其他的别名一样，否者会覆盖之前的相同别名的证书信息。别名即key-value中的key。
     * @return OkHttpClient客户端实例
     */
    public static OkHttpClient getHttpsClient(InputStream caInputStream, String cAalias) throws CertificateException {
        byte[] certificate = readCertificate(caInputStream, cAalias);

        OkHttpClient cached = VERIFY_CA_CLIENTS.get(fingerprint(certificate));
        if (cached != null) {
            return cached;
        }
        synchronized (VERIFY_CA_CLIENTS) {
            // 双重检查：并发首次调用时别各自建一个，后者覆盖前者白白泄漏一个连接池
            OkHttpClient raced = VERIFY_CA_CLIENTS.get(fingerprint(certificate));
            if (raced != null) {
                return raced;
            }
            OkHttpClient built = buildVerifyCaClient(certificate, cAalias);
            VERIFY_CA_CLIENTS.put(fingerprint(certificate), built);
            return built;
        }
    }

    /**
     * 读完证书内容并校验入参。
     *
     * <p>先把流读成字节再建 KeyStore：既要拿内容算指纹当缓存键，也要避免建 KeyStore
     * 时流已被读掉一半。这里不关调用方的流（谁打开谁关闭）。
     */
    private static byte[] readCertificate(InputStream caInputStream, String cAalias) {
        if (caInputStream == null || cAalias == null || cAalias.isBlank()) {
            throw new IllegalArgumentException("[ca] and [alias] must not be null!");
        }
        byte[] certificate;
        try {
            certificate = caInputStream.readAllBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("读取 CA 证书失败", e);
        }
        if (certificate.length == 0) {
            throw new IllegalArgumentException("[ca] must not be empty!");
        }
        return certificate;
    }

    /**
     * 证书内容指纹，用作缓存键。取 SHA-256 而不是别名：别名由调用方随手起，
     * 两张不同证书完全可能叫同一个名字。
     */
    static String fingerprint(byte[] certificate) {
        try {
            MessageDigest digest = newSha256Digest();
            return HexFormat.of().formatHex(digest.digest(certificate));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 是 JDK 必须支持的，走到这里说明 JRE 被裁过
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /**
     * SHA-256 的取用口子。
     *
     * <p>正常 JRE 上 {@link MessageDigest#getInstance(String)} 不可能失败，上面那个 catch 于是在真机上永远走不到；
     * 抽成包内可见的方法是为了让测试能用 {@code mockStatic(..., CALLS_REAL_METHODS)} 把它换成抛
     * {@code NoSuchAlgorithmException}，从而验证兜底文案与 cause 保留，而不是靠"读一遍代码看着对"。
     */
    static MessageDigest newSha256Digest() throws NoSuchAlgorithmException {
        return MessageDigest.getInstance("SHA-256");
    }

    /**
     * 按传入的 CA 构建"需要校验证书"的客户端。
     */
    private static OkHttpClient buildVerifyCaClient(byte[] certificate, String cAalias) throws CertificateException {
        X509TrustManager verifyCaTrustManager;
        SSLSocketFactory verifyCaSocketFactory;
        try {
            KeyStore keyStore = getKeyStore(new ByteArrayInputStream(certificate), cAalias);
            TrustManagerFactory trustManagerFactory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustManagerFactory.init(keyStore);
            verifyCaTrustManager = requireSingleX509TrustManager(trustManagerFactory.getTrustManagers());

            // 这里传TLS或SSL其实都可以的
            SSLContext sslContext = newTlsContext(verifyCaTrustManager);
            verifyCaSocketFactory = sslContext.getSocketFactory();
        } catch (CertificateException e) {
            // 证书本身不合法：原样抛出去，调用方传了坏证书要能一眼看出来
            throw e;
        } catch (IOException | NoSuchAlgorithmException | KeyStoreException | KeyManagementException e) {
            throw new IllegalStateException("初始化校验 CA 的 SSLContext 失败", e);
        }

        /*
         * 证书里预设有 hostname 时，默认的 hostname 校验就够了，不要再覆写；
         * 只有服务端证书不含 hostname 的少数场景才需要 hostnameVerifier 恒 true，
         * 那是调用方的决定，不该由工具类替所有人关掉。
         */
        return new OkHttpClient.Builder()
                // 设置读取超时时间
                .readTimeout(READ_TIMEOUT, TimeUnit.SECONDS)
                // 设置写的超时时间
                .writeTimeout(WRITE_TIMEOUT, TimeUnit.SECONDS)
                // 设置连接超时时间
                .connectTimeout(CONNECT_TIMEOUT, TimeUnit.SECONDS)
                // 使用连接池
                .connectionPool(pool())
                .sslSocketFactory(verifyCaSocketFactory, verifyCaTrustManager)
                .build();
    }

    /**
     * 建"只信这一张 CA"的 TLS 上下文。
     *
     * <p>抽成包内可见的方法，同样是给 {@code catch (IOException | NoSuchAlgorithmException | KeyStoreException | KeyManagementException)}
     * 留一个能被测到的口子：正常 JDK 上这四种异常都很难自然发生，测试把它替换成抛
     * {@code KeyManagementException}，验证包装后的文案与 cause。
     */
    static SSLContext newTlsContext(TrustManager trustManager)
            throws NoSuchAlgorithmException, KeyManagementException {
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, new TrustManager[]{trustManager}, new SecureRandom());
        return sslContext;
    }

    /**
     * 初始化HTTP客户端
     *
     */
    private static void initHttpClient() {
        // 进行数据初始化
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                // 设置读取超时时间
                .readTimeout(READ_TIMEOUT, TimeUnit.SECONDS)
                // 设置写的超时时间
                .writeTimeout(WRITE_TIMEOUT, TimeUnit.SECONDS)
                // 设置连接超时时间
                .connectTimeout(CONNECT_TIMEOUT, TimeUnit.SECONDS)
                // 使用连接池
                .connectionPool(pool());
        httpClient = builder.build();
    }

    /**
     * 初始化"不校验证书"的HTTPS客户端。
     *
     * <p>校验证书的那种不是单例，入口在 {@link #getHttpsClient(InputStream, String)}。
     */
    private static void initHttpsClient() throws NoSuchAlgorithmException, KeyManagementException {
        // 先调用helper方法，初始化
        initTrustAllSslContext();

        // 进行数据初始化
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                // 设置读取超时时间
                .readTimeout(READ_TIMEOUT, TimeUnit.SECONDS)
                // 设置写的超时时间
                .writeTimeout(WRITE_TIMEOUT, TimeUnit.SECONDS)
                // 设置连接超时时间
                .connectTimeout(CONNECT_TIMEOUT, TimeUnit.SECONDS)
                // 使用连接池
                .connectionPool(pool());

        // 不需要校验证书：换成"什么都不验"的 SSL 工厂
        builder.sslSocketFactory(sslSocketFactory, trustManager);

        // 不校验 url中的hostname(直接返回true，表示不校验hostname)
        // 注:hostname 指 ip/域名
        builder.hostnameVerifier((String hostname, SSLSession session) -> true);

        httpsClient = builder.build();
    }

    /**
     * 从 TrustManagerFactory 的结果里取出唯一的 {@link X509TrustManager}。
     *
     * <p>正常情况下 JDK 一定返回"一个 X509 实现"，所以这个检查跑不到失败分支——
     * 抽成独立方法是为了能用一组坏输入直接验证它，而不是留一段谁也执行不到的防御代码。
     * 真正的风险在于自定义 Provider 或用了非 X509 的 TrustManagerFactory 时，
     * 后续 {@code sslContext.init} 会拿到错误类型的 TrustManager，报一个和现场毫无关系的异常。</p>
     */
    static X509TrustManager requireSingleX509TrustManager(TrustManager[] trustManagers) {
        if (trustManagers == null || trustManagers.length != 1 || !(trustManagers[0] instanceof X509TrustManager)) {
            throw new IllegalStateException("Unexpected default trust managers:" + Arrays.toString(trustManagers));
        }
        return (X509TrustManager) trustManagers[0];
    }

    /**
     * 使用连接池，复用HTTP/HTTPS连接
     * <p>
     * Sets the connection pool used to recycle HTTP and HTTPS connections.
     *
     */
    private static ConnectionPool pool() {
        return new ConnectionPool(100, 5, TimeUnit.MINUTES);
    }

    /**
     * 为"不校验证书"的客户端准备 SSL 工厂与 TrustManager。
     *
     * <p>需要校验证书时不再走这里：那条路按 CA 指纹各建一套，见 {@link #buildVerifyCaClient}。
     */
    private static void initTrustAllSslContext() throws NoSuchAlgorithmException, KeyManagementException {
        // https请求，不作证书校验
        trustManager = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] arg0, String arg1) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] arg0, String arg1) {
                // 不验证
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };

        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, new TrustManager[]{trustManager}, new SecureRandom());
        sslSocketFactory = sslContext.getSocketFactory();
    }

    /**
     * 获取(密钥及证书)仓库
     * 注:该仓库用于存放 密钥以及证书
     *
     * @param caInputStream CA证书(此证书应由要访问的服务端提供)
     * @param cAalias       别名
     *                      注意:别名应该是唯一的， 别名不要和其他的别名一样，否者会覆盖之前的相同别名的证书信息。别名即key-value中的key。
     * @return 密钥、证书 仓库
     * @throws KeyStoreException        异常信息
     * @throws CertificateException     异常信息
     * @throws IOException              异常信息
     * @throws NoSuchAlgorithmException 异常信息
     */
    // 包内可见（而非 private）是给单测留的观测口：仓库里装了几张证书，只有直接读 KeyStore 才能断言。
    // 走 getHttpsClient 间接验证做不到——TrustManagerFactory.init(null) 是合法调用，会悄悄退回 JDK 默认信任集。
    static KeyStore getKeyStore(InputStream caInputStream, String cAalias)
            throws KeyStoreException, CertificateException, IOException, NoSuchAlgorithmException {
        // 证书工厂
        CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");

        // 秘钥仓库
        KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());

        keyStore.load(null);
        keyStore.setCertificateEntry(cAalias, certificateFactory.generateCertificate(caInputStream));

        return keyStore;
    }
}