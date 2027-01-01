# Arthas 使用笔记

> **2026-12-30 校对**：原文指的是 `spring-boot-example` 模块与 `com.spring.boot.example.*` 包，
> 那个模块在 4.6 重构中已删除。要练 Attach 请用 `asura-arthas`（主类
> `org.asura.arthas.AsuraArthasApplication`，HTTP 8091，arthas 自己的 telnet 3658 / http 8563），
> 或任意一个 `asura-*` 可启动模块。arthas-boot.jar 用最新版即可，命令没变。

#### 启动被测应用

```bash
java -jar asura-arthas/target/asura-arthas-1.6.11-SNAPSHOT.jar
```

#### 启动 arthas

```shell
cd <arthas 解压目录>

java -jar arthas-boot.jar      # 按提示选上面那个 Java 进程

```
#### 查看 dashboard

dashboard

#### 通过 thread 命令来获取到应用进程的 Main Class

thread 1会打印线程 ID 1 的栈，通常是 main 函数的线程。

thread 1 | grep 'main('

#### watch

通过 watch 查看某个方法的返回值。以 `asura-arthas` 的报价接口为例：

watch org.asura.arthas.web.OrderController quote '{params, returnObj, throwExp}' -x 2

换成你要观察的 `类全名 方法名` 即可。

#### 退出 arthas

如果只是退出当前的连接，可以用quit或者exit命令。Attach 到目标进程上的 arthas 还会继续运行，端口会保持开放，下次连接时可以直接连接上。

如果想完全退出 arthas，可以执行stop命令。
