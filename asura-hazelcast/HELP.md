# asura-hazelcast 验证与排查

这个模块只有一件事需要验证：**两个节点是不是真的连成了一个集群**。接口能返回 200 说明不了任何问题——单机配置下两个进程各写各的 map，所有接口都正常，只有跨节点读才会露馅。

## 一、单机验证（8180）

```bash
cd /Users/rock/IdeaProjects/jxf-boot
mvn -pl asura-hazelcast -am -DskipTests=true clean package
java -jar asura-hazelcast/target/asura-hazelcast-1.6.0-SNAPSHOT.jar > /tmp/hz-8180.log 2>&1 &
```

等日志出现 `Tomcat started on port 8180` 后：

```bash
curl -s localhost:8180/actuator/health
# {"groups":["liveness","readiness"],"status":"UP"}

curl -s localhost:8180/api/cluster
# {"cluster":"asura-single","size":1,"local":"72c94c42","members":["/192.168.64.1:5701"]}

curl -s -X POST localhost:8180/api/counters/smoke/increment    # {"name":"smoke","value":1,...}
curl -s -X POST localhost:8180/api/counters/smoke/increment    # {"name":"smoke","value":2,...}
curl -s localhost:8180/api/counters/smoke                      # value 2
curl -s -X DELETE localhost:8180/api/counters/smoke            # value 0
curl -s localhost:8180/api/counters/never-used                 # value 0，不是 404
curl -s -o /dev/null -w "%{http_code}\n" localhost:8180/api/counters/smoke/increment   # 405
```

`size` 必须是 1。这里是 1 是对的——单机就该是一个成员。

## 二、双节点验证（8181 + 8182）

### 启动

一个 jar 里有三个启动类，`repackage` 只认主类，A1/A2 要用 `PropertiesLauncher` 指定：

```bash
cd /Users/rock/IdeaProjects/jxf-boot
JAR=asura-hazelcast/target/asura-hazelcast-1.6.0-SNAPSHOT.jar

java -Dloader.main=org.asura.hazelcast.AsuraHazelcastApplicationA1 -cp $JAR \
     org.springframework.boot.loader.launch.PropertiesLauncher > /tmp/hz-a1.log 2>&1 &

java -Dloader.main=org.asura.hazelcast.AsuraHazelcastApplicationA2 -cp $JAR \
     org.springframework.boot.loader.launch.PropertiesLauncher > /tmp/hz-a2.log 2>&1 &
```

先起 A1 再起 A2，中间隔 5 秒左右即可；顺序反过来也行，先起的会在发现端口上重试。

### 判定顺序

按这个顺序查，第一个不通过的就停下，不要往下走：

```bash
# 1. 两个进程都起来了
grep "Tomcat started" /tmp/hz-a1.log /tmp/hz-a2.log
# /tmp/hz-a1.log:...Tomcat started on port 8181 (http)...
# /tmp/hz-a2.log:...Tomcat started on port 8182 (http)...

# 2. 两边看到的成员数都是 2，且成员列表一致
curl -s localhost:8181/api/cluster
curl -s localhost:8182/api/cluster
# {"cluster":"asura-cluster","size":2,"local":"2afc91ab","members":["/127.0.0.1:5702","/127.0.0.1:5703"]}
# {"cluster":"asura-cluster","size":2,"local":"e86f5172","members":["/127.0.0.1:5702","/127.0.0.1:5703"]}

# 3. A1 写、A2 读：值相同，member 不同
curl -s -X POST localhost:8181/api/counters/demo/increment
# {"name":"demo","value":1,"member":"2afc91ab","cluster":"asura-cluster"}
curl -s -X POST localhost:8181/api/counters/demo/increment
# {"name":"demo","value":2,"member":"2afc91ab","cluster":"asura-cluster"}
curl -s localhost:8182/api/counters/demo
# {"name":"demo","value":2,"member":"e86f5172","cluster":"asura-cluster"}
```

第 3 步是唯一能证明分布式成立的检查：`value` 一样、`member` 不一样。

```bash
# 4. 反向再确认一次
curl -s -X POST localhost:8182/api/counters/demo/increment    # value 3，member e86f5172
curl -s localhost:8181/api/counters/demo                      # value 3，member 2afc91ab
curl -s localhost:8181/api/counters                           # {"demo":3}
```

### 收尾

```bash
python3 -c "
import os, signal, subprocess
out = subprocess.run(['ps','-eo','pid,command'], capture_output=True, text=True).stdout
for line in out.splitlines():
    if 'asura-hazelcast-1.0.0' in line and 'grep' not in line:
        os.kill(int(line.split()[0]), signal.SIGKILL)
        print('killed', line.split()[0])
"
lsof -nP -iTCP -sTCP:LISTEN | grep -E ':(8180|8181|8182|5701|5702|5703) ' || echo "端口已释放"
```

**macOS 上 `kill -9` / `pkill` 对这个 java 进程无效**，杀完 `lsof` 还能看到监听。用上面这段 python 才干净。

## 三、排查表

| 症状 | 原因 | 处理 |
| --- | --- | --- |
| 启动报 `Port 8080 was already in use`，明明 yaml 里写的 8180 | `target/classes` 里残留了旧的 `application.properties` 和 `application-dev.properties`，dev profile 把 `server.port` 覆盖回 8080 | `mvn clean package`。删过资源文件就必须 clean |
| 启动报 `No qualifying bean of type 'com.hazelcast.core.HazelcastInstance'` | 少了 `spring-boot-hazelcast` 依赖（Boot 4 把自动配置拆出来了） | 确认 pom 里有这个依赖，只有 `hazelcast` + `hazelcast-spring` 不够 |
| 启动报 `Found multiple @SpringBootConfiguration annotated classes` | 模块里有 3 个 `@SpringBootApplication`，测试没指定用哪个 | `@SpringBootTest(classes = AsuraHazelcastApplication.class)` |
| `GET /api/cluster` 的 `size` 是 1 | 两个节点没连上：要么用了单机配置（`tcp-ip.enabled: false`），要么集群名不一致，要么 member-list 指错端口 | 确认两边都加载 `my-hazelcast-cluster.yaml`、`cluster-name` 都是 `asura-cluster`；看日志里的 `Node could not join cluster at node:` 后跟的原因 |
| 日志出现 `the target cluster has a different cluster-name` | 5701 上跑着另一个集群（比如单机实例），A1 顺延到 5702 后去连 5701 被拒 | 正常现象，A1 会继续找其他成员。把 5701 上的旧进程停掉更干净 |
| 日志出现 `Some of the ports seem occupied!` | 5701 被占，Hazelcast 自动顺延到 5702/5703 | 正常信息，不是错误。只要 `members` 里能看到两个地址就行 |
| `members` 显示 5702/5703 而不是 5701/5702 | 同上，端口顺延 | 正常。`member-list` 只要包含其中任意一个实际端口就能连上 |
| 两个节点 `size` 都是 2，但 A2 读不到 A1 写的值 | 两个 map 名不一致，或者一边用了不同的 `map.default` 配置 | map 名必须是 `CounterService.MAP_NAME`（`counters`）；确认两边加载的是同一份集群 yaml |
| 并发自增数少了 | 用了 `get` + `set` 而不是 `merge` | 自增必须走 `IMap.merge(k, 1L, Long::sum)` |
| `kill -9` 后端口还占着 | macOS 上这个 java 进程对 `kill` 不响应 | 用 `python3 -c "import os,signal; os.kill(<pid>,9)"`，再用 `lsof` 复核 |

## 四、跑测试

```bash
# 单元 10 条，约 20 秒（Hazelcast 实例启动本身就慢）
mvn -B -pl asura-hazelcast -am test

# 集成 6 条，要加 integration profile，否则 surefire 会跳过 *IT.java
mvn -B -pl asura-hazelcast verify -Pintegration
```

测试自己占 67xx / 68xx 端口段，不会和 5701/5702 冲突。如果测试报端口占用，先查这两个段：

```bash
lsof -nP -iTCP -sTCP:LISTEN | grep -E ':6[78]0[0-9] '
```