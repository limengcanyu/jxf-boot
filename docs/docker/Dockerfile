# 多阶段构建：把 spring-boot 插件打出来的 fat jar 做成镜像。
#
# 2026-12-30 校对（Boot 4.2.1 / Java 25）：
#   1. 基础镜像 17-jre → 25：本仓库 target 是 Java 25，17 的 JRE 加载不了这些类文件。
#   2. `-Djarmode=layertools` 在 Boot 4 已移除，换成 `-Djarmode=tools ... extract --layers`
#      （实测 `java -Djarmode=layertools` 报 Unsupported jarmode）。
#   3. 解出来的 app.jar 是普通可执行 jar，清单里带 `Class-Path: lib/...`，所以依赖必须落在
#      同级 lib/ 下；`--launcher` 是另一种布局，这里不用。
#   4. 启动器类名从 `...loader.JarLauncher` 挪到 `...loader.launch.JarLauncher`，
#      但这里直接 `java -jar app.jar`，不写类名，所以与类名无关。
#
# 用法（在模块目录下，先 mvn package）：
#   docker build -f ../../docs/docker/Dockerfile -t asura-basic:1.6.11-SNAPSHOT .
#   docker run --rm -p 8081:8081 asura-basic:1.6.11-SNAPSHOT

FROM eclipse-temurin:25-jdk AS builder
WORKDIR /build
ARG JAR_FILE=target/*.jar
COPY ${JAR_FILE} app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination extracted \
 # 没有 SNAPSHOT 依赖时这一层是空目录，建出来让下面的 COPY 不会因"路径不存在"失败
 && mkdir -p extracted/snapshot-dependencies/lib

FROM eclipse-temurin:25-jre
WORKDIR /application

# 依赖单独一层：改业务代码只重建最后两层
COPY --from=builder /build/extracted/dependencies/lib ./lib
COPY --from=builder /build/extracted/snapshot-dependencies/lib ./lib
COPY --from=builder /build/extracted/application/app.jar ./app.jar

ENV JAVA_OPTS="-Xms20m -Xmx20m"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
