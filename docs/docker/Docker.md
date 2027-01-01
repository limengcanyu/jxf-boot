### Docker

> **2026-12-30 校对**：原文用的 `spring-boot-prometheus` 模块在 4.6 重构中已删除，
> 镜像名也不再是 `jiangxingfeng/spring-boot-prometheus`。现在打镜像用同目录的
> `Dockerfile`（Boot 4 / Java 25 已适配，实测能起），在**任意可启动模块**目录下执行：

```bash
cd asura-basic                     # 换成你要打包的模块
mvn -B -ntp package -DskipTests    # 产出 target/asura-basic-1.6.11-SNAPSHOT.jar
docker build -f ../docs/docker/Dockerfile -t asura-basic:1.6.11-SNAPSHOT .

docker run --rm --name asura-basic -p 8174:8174 asura-basic:1.6.11-SNAPSHOT
docker logs -f asura-basic         # 等 "Started AsuraBasicApplication"
docker stop asura-basic            # --rm 会自动删容器
docker rmi asura-basic:1.6.11-SNAPSHOT
```

镜像里的 jar 只是 boot 插件的产物，所以 `-Dserver.port=...` 这类程序参数要放在镜像名**后面**；
JVM 参数用 `JAVA_OPTS`：

```bash
docker run --rm -e JAVA_OPTS="-Xms64m -Xmx64m" -p 8174:8174 asura-basic:1.6.11-SNAPSHOT --server.port=8174
```

不想要 Dockerfile 也能上容器：`asura-deploy` 演示了 Jib（无需 Docker 与 Dockerfile）与
Eclipse JKube（顺带生成 K8s 清单）两条路，见该模块 `README.md`。

### JVM

-Xms20m -Xmx20m
