package org.asura.deploy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端口、profile、jar 名在**四个地方各写了一遍**，没有任何编译期机制保证它们一致：
 *
 * <ol>
 *   <li>{@code application.properties}：{@code server.port=${SERVER_PORT:8160}}、默认 profile</li>
 *   <li>pom 里 JKube 的 {@code <env>}：注入容器的 {@code SERVER_PORT}</li>
 *   <li>pom 里 JKube 的 {@code <services>}：Service 的 port / targetPort</li>
 *   <li>pom 的 {@code <finalName>} 与 JKube 的 {@code entryPoint}：镜像里的 jar 路径</li>
 * </ol>
 *
 * <p>这四处不一致时**都不会构建失败**：镜像照打、Pod 照起，然后 Service 指向一个没人监听的端口，
 * 或者 {@code java -jar} 找不到 jar 直接退出。所以这里用测试把它们钉在一起——
 * 改了一处忘了另一处，`mvn test` 就会红。
 */
class DeployConfigConsistencyTest {

    private static final Path MODULE_DIR = Path.of(System.getProperty("user.dir"));
    private static final String APP_CLASS = "org.asura.deploy.AsuraDeployApplication";

    @Test
    @DisplayName("application.properties：应用名、端口与 profile 都留了环境变量入口")
    void applicationPropertiesShape() {
        Properties props = properties("application.properties");

        assertThat(props.getProperty("spring.application.name")).isEqualTo("asura-deploy");
        // :8160 与 :dev 这两个默认值意味着"不传环境变量也能起来"，缺了冒号后半段就是启动即失败
        assertThat(props.getProperty("server.port")).isEqualTo("${SERVER_PORT:8160}");
        assertThat(props.getProperty("spring.profiles.active")).isEqualTo("${PROFILE:dev}");
    }

    @Test
    @DisplayName("dev / prd 两份 profile 文件只有 env.current 一项，键名与取值都对得上")
    void profileFilesAgree() {
        Properties dev = properties("application-dev.properties");
        Properties prd = properties("application-prd.properties");

        // 键集合完全一致：某一份里把 env.current 打成 env.currnet 的话，那份 profile 下恒为 unknown
        assertThat(names(dev)).isEqualTo(Set.of("env.current"));
        assertThat(names(prd)).isEqualTo(Set.of("env.current"));
        assertThat(dev.getProperty("env.current")).isEqualTo("dev");
        assertThat(prd.getProperty("env.current")).isEqualTo("prd");
    }

    @Test
    @DisplayName("JKube 注入的 SERVER_PORT / PROFILE 与 properties 的默认值不冲突")
    void jkubeEnvMatchesProperties() {
        Map<String, String> env = jkubeEnv();
        String defaultPort = placeholderDefault(properties("application.properties").getProperty("server.port"));

        assertThat(env).containsEntry("SERVER_PORT", defaultPort);
        // PROFILE=prd 是"镜像默认按生产跑"，而 properties 里不传时默认 dev——两者是不同场景，各自钉住
        assertThat(env).containsEntry("PROFILE", "prd");
        // Jib 那条路在 docker run 里写了 -e TZ=Asia/Shanghai，K8s 清单里必须有同一项，
        // 否则同一个镜像两条路的时间戳一个本地一个 UTC
        assertThat(env).containsEntry("TZ", "Asia/Shanghai");
        assertThat(placeholderDefault(properties("application.properties").getProperty("spring.profiles.active")))
                .isEqualTo("dev");
    }

    @Test
    @DisplayName("Service 的 port 与 targetPort 相等，且等于容器里应用真正监听的端口")
    void servicePortMatchesContainerPort() {
        Element service = firstTag(pom(), "services");
        Element port = firstTag((Element) service, "port");

        String servicePort = text(port, "port");
        assertThat(text(port, "targetPort")).isEqualTo(servicePort);
        // 这条才是关键：Service 指到 8160，而 SERVER_PORT 也是 8160，容器里才真的有人监听
        assertThat(servicePort).isEqualTo(jkubeEnv().get("SERVER_PORT"));
        assertThat(text(service, "type")).isEqualTo("ClusterIP");
    }

    @Test
    @DisplayName("镜像里的 jar 路径按 finalName 拼，两处不能各写各的")
    void entryPointJarMatchesFinalName() {
        Document pom = pom();
        String finalName = text(firstTag(pom, "build"), "finalName");
        String entryPoint = text(firstTag(pom, "entryPoint"), "shell");

        assertThat(finalName).isEqualTo("asura-deploy-${project.version}");
        // entryPoint 里那段必须是 maven/<finalName>.jar，改了 finalName 没改这里 → docker run 时 Unable to access jarfile
        assertThat(entryPoint).contains("maven/" + finalName + ".jar");
    }

    @Test
    @DisplayName("三个插件指向同一个启动类，controllerName 与 artifactId 一致")
    void pluginsPointToSameMainClass() {
        Document pom = pom();

        assertThat(text(firstTag(pom, "container"), "mainClass")).isEqualTo(APP_CLASS);
        Element bootPlugin = pluginByArtifactId(pom, "spring-boot-maven-plugin");
        assertThat(text((Element) bootPlugin.getElementsByTagName("configuration").item(0), "mainClass"))
                .isEqualTo(APP_CLASS);
        // controllerName 决定 Deployment 的名字，写成别的会和 Service 名字对不上。
        // pom 里写的是 ${project.artifactId}，测试里没有 Maven 的插值器，只能按同一个表达式手工展开
        Element resources = firstTag(pom, "resources");
        assertThat(resolveArtifactId(text(resources, "controllerName"))).isEqualTo("asura-deploy");
    }

    // ---------- 读文件 ----------

    private Properties properties(String name) {
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(MODULE_DIR.resolve("src/main/resources").resolve(name))) {
            props.load(in);
        } catch (Exception e) {
            throw new IllegalStateException("读不到 " + name + "（工作目录 " + MODULE_DIR + "）", e);
        }
        return props;
    }

    private Document pom() {
        try (InputStream in = Files.newInputStream(MODULE_DIR.resolve("pom.xml"))) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // pom 用默认命名空间但没有前缀，关掉 namespaceAware 就能按标签名直接找
            factory.setNamespaceAware(false);
            return factory.newDocumentBuilder().parse(in);
        } catch (Exception e) {
            throw new IllegalStateException("读不到 pom.xml（工作目录 " + MODULE_DIR + "）", e);
        }
    }

    private Map<String, String> jkubeEnv() {
        Map<String, String> env = new LinkedHashMap<>();
        NodeList entries = firstTag(pom(), "env").getChildNodes();
        for (int i = 0; i < entries.getLength(); i++) {
            Node node = entries.item(i);
            if (node instanceof Element element) {
                env.put(element.getTagName(), element.getTextContent().trim());
            }
        }
        return env;
    }

    /** pom 里的 {@code ${project.artifactId}} 在本模块下恒等于 asura-deploy。 */
    private static String resolveArtifactId(String value) {
        return value.replace("${project.artifactId}", "asura-deploy");
    }

    private static Set<String> names(Properties props) {
        return props.stringPropertyNames();
    }

    /** 从 {@code ${SERVER_PORT:8160}} 里取出 8160。 */
    private static String placeholderDefault(String placeholder) {
        int colon = placeholder.indexOf(':');
        int end = placeholder.lastIndexOf('}');
        assertThat(colon).as("占位符 %s 必须带默认值（冒号后半段）", placeholder).isPositive();
        return placeholder.substring(colon + 1, end);
    }

    private static Element firstTag(Document doc, String tag) {
        return firstTag((Node) doc, tag);
    }

    private static Element firstTag(Element element, String tag) {
        return firstTag((Node) element, tag);
    }

    private static Element firstTag(Node node, String tag) {
        NodeList found = node instanceof Document doc
                ? doc.getElementsByTagName(tag)
                : ((Element) node).getElementsByTagName(tag);
        assertThat(found.getLength()).as("pom 里应有 <%s>", tag).isPositive();
        return (Element) found.item(0);
    }

    private static String text(Element parent, String tag) {
        return firstTag(parent, tag).getTextContent().trim();
    }

    private static Element pluginByArtifactId(Document pom, String artifactId) {
        NodeList plugins = pom.getElementsByTagName("plugin");
        for (int i = 0; i < plugins.getLength(); i++) {
            Element plugin = (Element) plugins.item(i);
            if (artifactId.equals(text(plugin, "artifactId"))) {
                return plugin;
            }
        }
        throw new AssertionError("pom 里缺少插件 " + artifactId);
    }

}