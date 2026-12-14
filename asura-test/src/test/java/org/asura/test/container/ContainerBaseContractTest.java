package org.asura.test.container;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 容器基类的共同约定。
 *
 * <p>这 12 个基类被全仓 60 多个 IT 继承，它们的坑是"只在别人机器上炸"的那种，
 * 所以这里不启动容器，只用反射查契约——新增基类会被自动纳入，漏了立刻红。</p>
 *
 * <p>为什么不用真容器测：基类的可执行行几乎都在"起容器 + 注入属性"里，
 * 起 mongo/es/rocketmq/pulsar 一遍要几分钟，而它们各自已经被使用方的 IT 真实跑过。
 * 单测该守的是"写法约定"，不是"镜像能不能拉下来"。</p>
 */
class ContainerBaseContractTest {

    /** class 输出目录里的容器基类包，用资源定位，不依赖当前工作目录。 */
    private static List<Class<?>> baseClasses() throws IOException, URISyntaxException, ClassNotFoundException {
        // 不能用 getResource("/org/asura/test/container")：classpath 上先命中的是 test-classes，
        // 那里只有本测试类自己。按 code source 反推 target，再进主源码的输出目录。
        Path testClasses = Path.of(ContainerBaseContractTest.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        Path dir = testClasses.getParent().resolve("classes").resolve("org/asura/test/container");
        List<Class<?>> classes = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                if (!name.endsWith(".class") || name.contains("$")) {
                    continue;
                }
                String className = ContainerBaseContractTest.class.getPackageName()
                        + "." + name.substring(0, name.length() - ".class".length());
                // initialize=false：一旦初始化就会在静态块里真的 start 容器
                classes.add(Class.forName(className, false, ContainerBaseContractTest.class.getClassLoader()));
            }
        }
        return classes;
    }

    @Test
    @DisplayName("容器基类一个都不能少：扫到 11 个，少一个说明有人把基类挪走或改名了")
    void allBaseClassesAreFound() throws Exception {
        List<Class<?>> classes = baseClasses();

        // 11 = 10 个单容器基类 + 1 个 MySQL+Mongo 组合基类；新增基类要一起改这个数（刻意的：让 diff 里看见）
        assertThat(classes).hasSize(11);
        assertThat(classes).allSatisfy(type -> {
            assertThat(type.getSimpleName()).startsWith("Abstract").endsWith("IntegrationTest");
            assertThat(Modifier.isAbstract(type.getModifiers())).isTrue();
            assertThat(Modifier.isPublic(type.getModifiers())).isTrue();
        });
    }

    @Test
    @DisplayName("每个基类都必须 disabledWithoutDocker=true：没有 Docker 的机器上要跳过，不能红")
    void everyBaseClassSkipsWithoutDocker() throws Exception {
        for (Class<?> type : baseClasses()) {
            // getAnnotation 而不是 getDeclaredAnnotation：组合基类
            // AbstractMySQLMongoIntegrationTest 继承父类声明的 @Testcontainers（该注解是 @Inherited）
            Testcontainers annotation = type.getAnnotation(Testcontainers.class);
            assertThat(annotation)
                    .as("%s 缺 @Testcontainers（没有 Docker 时会直接失败而不是跳过）", type.getSimpleName())
                    .isNotNull();
            assertThat(annotation.disabledWithoutDocker())
                    .as("%s 的 disabledWithoutDocker 必须是 true", type.getSimpleName())
                    .isTrue();
        }
    }

    @Test
    @DisplayName("容器字段禁止加 @Container：加了就每个测试类启停一次，第二个类会连到已停的容器")
    void containerFieldsMustNotBeAnnotated() throws Exception {
        for (Class<?> type : baseClasses()) {
            for (Field field : type.getDeclaredFields()) {
                assertThat(field.getDeclaredAnnotation(Container.class))
                        .as("%s.%s 加了 @Container：容器会变成类级启停，Spring 缓存的上下文会指向已停止的容器",
                                type.getSimpleName(), field.getName())
                        .isNull();
            }
        }
    }

    @Test
    @DisplayName("每个基类都要有静态 @DynamicPropertySource：容器地址得自动进 Environment")
    void everyBaseClassInjectsProperties() throws Exception {
        for (Class<?> type : baseClasses()) {
            List<String> injectors = new ArrayList<>();
            for (Method method : type.getDeclaredMethods()) {
                if (method.getDeclaredAnnotation(DynamicPropertySource.class) != null) {
                    assertThat(Modifier.isStatic(method.getModifiers()))
                            .as("%s.%s 的 @DynamicPropertySource 必须是 static", type.getSimpleName(), method.getName())
                            .isTrue();
                    assertThat(method.getParameterCount()).isEqualTo(1);
                    assertThat(method.getParameterTypes()[0]).isEqualTo(
                            org.springframework.test.context.DynamicPropertyRegistry.class);
                    injectors.add(method.getName());
                }
            }
            // Consul 例外：config.import 在 EnvironmentPostProcessor 阶段就要解析，只能走系统属性，
            // 它的属性注入写在 static 块里而不是 @DynamicPropertySource
            if (type.getSimpleName().equals("AbstractConsulIntegrationTest")) {
                continue;
            }
            assertThat(injectors)
                    .as("%s 没有静态 @DynamicPropertySource，容器地址不会进 Environment", type.getSimpleName())
                    .isNotEmpty();
        }
    }

    @Test
    @DisplayName("容器必须是「静态单例」持有：改成实例字段就退化成每个测试类起一次")
    void containerIsHeldInStaticField() throws Exception {
        for (Class<?> type : baseClasses()) {
            // 组合基类（MySQL+Mongo）自己不持容器，容器在父类里，所以要顺着父类链找
            for (Class<?> current = type; current != null && current != Object.class;
                 current = current.getSuperclass()) {
                List<Field> direct = containerFieldsOf(current);
                if (!direct.isEmpty()) {
                    final String owner = current.getSimpleName();
                    assertThat(direct).allSatisfy(field -> {
                        assertThat(Modifier.isStatic(field.getModifiers()))
                                .as("%s.%s 必须是 static（JVM 级单例）", owner, field.getName())
                                .isTrue();
                        assertThat(field.getName()).isUpperCase();
                    });
                    break;
                }
                // RocketMQ 这种"两个容器封进一个内部类"的写法：外层持有者必须是 static，
                // 内部类的字段反而不必 static（它跟着单例实例走）
                boolean holderFound = java.util.Arrays.stream(current.getDeclaredFields())
                        .anyMatch(field -> Modifier.isStatic(field.getModifiers())
                                && !containerFieldsOf(field.getType()).isEmpty());
                if (holderFound) {
                    break;
                }
                assertThat(current.getSuperclass())
                        .as("%s 及其父类都没有容器字段（静态单例）", type.getSimpleName())
                        .isNotEqualTo(Object.class);
            }
        }
    }

    private static List<Field> containerFieldsOf(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        for (Field field : type.getDeclaredFields()) {
            if (org.testcontainers.containers.Container.class.isAssignableFrom(field.getType())) {
                fields.add(field);
            }
        }
        return fields;
    }
}
