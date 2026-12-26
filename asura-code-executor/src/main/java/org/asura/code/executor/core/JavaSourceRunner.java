package org.asura.code.executor.core;

import lombok.extern.slf4j.Slf4j;
import org.asura.code.executor.config.CodeExecutorProperties;
import org.asura.code.executor.dto.ExecuteResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 把一段 Java 源码编译并运行在**独立子进程**里。
 *
 * <p>为什么不用进程内反射执行：原实现（已删除的 {@code JavaCodeExecutor}）用
 * {@code System.setOut/System.setErr} 把整个 JVM 的标准输出劫持到本次请求的缓存里，
 * 再加上 JUL root logger 的 handler 也是全局的。这带来三个躲不掉的问题：
 *
 * <ol>
 *   <li>同时来了两个请求，彼此的输出现场互相污染；</li>
 *   <li>提交的代码写了 {@code while(true){}}，30 秒后主线程只 {@code cancel(true)}，
 *       任务线程卡在不响应中断的循环里，{@code finally} 永远不执行，
 *       <b>整个应用的 System.out 就永久指向那个 Buffer</b>，日志从此刻起全部消失；</li>
 *   <li>提交的代码调 {@code System.exit(0)} 会直接把 Web 应用关掉。</li>
 * </ol>
 *
 * <p>子进程把这三件事一起解决了：输出走管道、超时直接 {@code destroyForcibly()}、
 * 退出码只影响子进程。
 *
 * <p><b>这不是安全沙箱。</b>子进程仍然以当前用户身份跑，能读写文件、能连网络。
 * 真正跑不可信代码需要容器/虚拟机级别的隔离，这里只做到"不污染主进程 + 有超时 + 有输出上限"。
 */
@Slf4j
@Component
public class JavaSourceRunner {

    /** 子进程堆上限，防止一段代码把机器内存吃光。 */
    private static final String HEAP_LIMIT = "-Xmx64m";

    private final CodeExecutorProperties properties;

    /**
     * 工作目录的创建方式。抽成字段是为了让"跑完删掉工作目录"能被确定性地测出来：
     * 默认实现落在 {@code java.io.tmpdir}，而那个位置是全机器共享的，多个进程同时跑测试时
     * 数目录会抖，"删除"这件事就没法用断言钉住（CI 上就假存活过一次）。
     */
    @FunctionalInterface
    interface WorkDirFactory {
        Path create(String prefix) throws IOException;
    }

    private final WorkDirFactory workDirFactory;

    // 一旦有第二个构造器，Spring 就不再有"唯一构造器"可用，必须显式指认生产用的那个——
    // 漏了它会报 `No default constructor found`，而且单元测试全绿（测试都是手工 new 的），
    // 只有起上下文的 IT 才炸（run 51786628895 的 full job 就是 14 条 IT 全 ERROR）。
    @Autowired
    public JavaSourceRunner(CodeExecutorProperties properties) {
        this(properties, Files::createTempDirectory);
    }

    JavaSourceRunner(CodeExecutorProperties properties, WorkDirFactory workDirFactory) {
        this.properties = properties;
        this.workDirFactory = workDirFactory;
    }

    /**
     * 编译并运行，入口固定为 {@code public static void main(String[])}。
     *
     * @param className 顶层类名，必须与源码里的 public class 一致
     * @param source    完整源码
     * @param args      传给 main 的参数
     */
    public ExecuteResult run(String className, String source, String... args) {
        long start = System.nanoTime();
        Path workDir = null;
        try {
            workDir = workDirFactory.create("asura-code-");
            Path sourceFile = workDir.resolve(className + ".java");
            Files.writeString(sourceFile, source, StandardCharsets.UTF_8);

            // 1) 编译：javac 也走子进程，编译器的错误输出和运行时的输出分开看
            Process javac = new ProcessBuilder(
                    toolPath("javac"),
                    "-encoding", "UTF-8",
                    "-nowarn",
                    "-d", workDir.toString(),
                    sourceFile.toString())
                    .directory(workDir.toFile())
                    .redirectErrorStream(true)
                    .start();

            // 编译用独立的预算：javac 冷启动的耗时与提交的业务逻辑无关，不能吃掉"能跑多久"的额度
            Captured compile = capture(javac, properties.maxOutputBytes(), properties.compileTimeout());
            if (compile.timedOut()) {
                return ExecuteResult.failed(
                        withDiagnostics("编译超时（" + formatLimit(properties.compileTimeout()) + "）", compile.text()),
                        elapsedMs(start));
            }
            if (javac.exitValue() != 0) {
                return ExecuteResult.compileFailed(scrub(compile.text(), workDir), elapsedMs(start));
            }

            // 2) 运行：class 文件已经在 workDir，注意带 package 的源码要把包名拼进去
            String mainClass = qualify(className, source);
            // 方法签名上的 args 是"传给 main 的参数"，必须在命令行末尾真的传过去：
            // 少了这一步，run("X", src, "a", "b") 的子进程 main 收到的还是空数组，
            // 签名承诺的能力等于没有（原来就是这样，只是没有调用方传参所以没人发现）。
            List<String> command = new ArrayList<>(List.of(
                    toolPath("java"),
                    HEAP_LIMIT,
                    "-XX:ActiveProcessorCount=1",
                    "-Dfile.encoding=UTF-8",
                    "-cp", workDir.toString(),
                    mainClass));
            if (args != null) {
                command.addAll(Arrays.asList(args));
            }
            Process java = new ProcessBuilder(command)
                    .directory(workDir.toFile())
                    .redirectErrorStream(true)
                    .start();

            Captured run = capture(java, properties.maxOutputBytes(), properties.timeout());
            if (run.timedOut()) {
                return ExecuteResult.failed(
                        withDiagnostics("执行超时（" + formatLimit(properties.timeout()) + "），子进程已被强制结束",
                                run.text()),
                        elapsedMs(start));
            }
            String output = scrub(run.text(), workDir);
            if (java.exitValue() != 0) {
                return ExecuteResult.failed("进程退出码 " + java.exitValue() + "\n" + output, elapsedMs(start));
            }
            return ExecuteResult.ok(output, elapsedMs(start));

        } catch (IOException e) {
            log.error("代码执行器启动失败", e);
            return ExecuteResult.failed("执行器启动失败：" + e.getMessage(), elapsedMs(start));
        } finally {
            deleteQuietly(workDir);
        }
    }

    /**
     * 读子进程输出，超时强杀。
     *
     * <p>必须一边跑一边读：子进程输出超过管道缓冲区（通常 64KB）就会堵住，
     * 如果先 {@code waitFor} 再读流，双方互相等，直接死锁。
     *
     * @param limit          输出保留上限（字符）
     * @param timeLimit      这一阶段允许的最长耗时，编译与运行各自传入自己的预算
     */
    Captured capture(Process process, int limit, Duration timeLimit) {
        CompletableFuture<Captured> reader =
                CompletableFuture.supplyAsync(() -> readLimited(process.getInputStream(), limit));
        try {
            boolean finished = process.waitFor(timeLimit.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
                String partial = "";
                try {
                    // 进程被杀之后流会立刻 EOF，这里通常能拿到死之前的输出
                    partial = reader.get(2, TimeUnit.SECONDS).text();
                } catch (Exception ignored) {
                    // 拿不到就算了，超时本身已经是要返回的信息
                }
                return new Captured(partial, true);
            }
            return reader.get(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            return new Captured("执行被中断", true);
        } catch (Exception e) {
            process.destroyForcibly();
            // TimeoutException 之类的 getMessage() 是 null，直接拼会得到"读取输出失败：null"
            String reason = Objects.requireNonNullElse(e.getMessage(), e.getClass().getSimpleName());
            return new Captured("读取输出失败：" + reason, true);
        }
    }

    Captured readLimited(InputStream in, int limit) {
        StringBuilder kept = new StringBuilder();
        boolean truncated = false;
        char[] buffer = new char[2048];
        // 按字符读而不是按字节拼：逐字节转 char 会把 UTF-8 的中文拆坏
        try (var reader = new java.io.InputStreamReader(in, StandardCharsets.UTF_8)) {
            int read;
            while ((read = reader.read(buffer)) != -1) {
                // 超过上限之后继续读、但不再保留，避免子进程因为管道满而卡住
                for (int i = 0; i < read; i++) {
                    if (kept.length() < limit) {
                        kept.append(buffer[i]);
                    } else {
                        truncated = true;
                    }
                }
            }
        } catch (IOException e) {
            log.debug("读取子进程输出中断：{}", e.getMessage());
        }
        String text = kept.toString();
        if (truncated) {
            text += "\n...（输出超过 " + limit + " 字符，已截断）";
        }
        return new Captured(text, false);
    }

    private static String qualify(String className, String source) {
        var matcher = java.util.regex.Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", java.util.regex.Pattern.MULTILINE)
                .matcher(source);
        return matcher.find() ? matcher.group(1) + "." + className : className;
    }

    static String toolPath(String tool) {
        Path candidate = Path.of(System.getProperty("java.home"), "bin", tool);
        return Files.isExecutable(candidate) ? candidate.toString() : tool;
    }

    /**
     * 超时时长的可读写法。
     *
     * <p>不能只用 {@code toSeconds()}：配置允许写 {@code 500ms}、{@code 1ms}（测试里就在用），
     * 直接取秒会显示成"编译超时（0 秒）"，看起来像是没配置。
     */
    /**
     * 把"超时前已经产生的输出"附到错误消息里。
     *
     * <p>{@link #capture} 在强杀之后会尽力补读一段尾巴（"这里通常能拿到死之前的输出"），
     * 但两个超时分支原来都把它扔掉了：调用方只看到"执行超时（10 秒）"，
     * 死循环之前打印的 {@code tick0/tick1} 全丢——而那几行正是判断"卡在哪一步"的唯一线索。
     *
     * <p>capture 拿不到尾巴时会返回自己合成的文案（{@code 执行被中断}、{@code 读取输出失败：…}），
     * 那两句不是子进程的输出，单独成段附上，不套"已产生的输出"这个标题。
     */
    static String withDiagnostics(String message, String output) {
        if (output == null || output.isBlank()) {
            return message;
        }
        if (output.startsWith("执行被中断") || output.startsWith("读取输出失败")) {
            return message + "\n" + output;
        }
        return message + "\n--- 超时前已产生的输出 ---\n" + output;
    }

    private static String formatLimit(Duration limit) {
        long millis = limit.toMillis();
        return millis < 1000 ? millis + " 毫秒" : limit.toSeconds() + " 秒";
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    static void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        try (var paths = Files.walk(dir)) {
            List<Path> ordered = new ArrayList<>(paths.toList());
            ordered.sort(Comparator.reverseOrder());
            for (Path path : ordered) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            log.debug("清理临时目录 {} 失败：{}", dir, e.getMessage());
        }
    }

    /**
     * 把临时目录的绝对路径从输出里抹掉。
     *
     * <p>javac 的报错自带完整路径（{@code /var/folders/.../asura-code-123/Typ.java:1: 错误}），
     * 把服务器上的目录结构原样丢给调用方既没用又多余。
     */
    static String scrub(String text, Path workDir) {
        if (text == null || workDir == null) {
            return text;
        }
        String raw = workDir.toString();
        return text.replace(raw + File.separator, "").replace(raw, ".");
    }

    record Captured(String text, boolean timedOut) {
    }
}