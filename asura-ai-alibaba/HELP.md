# asura-ai-alibaba 冒烟脚本

端口 **8176**。所有命令在本机实测过（Java 25 / Boot 4.2 / Redis 7），无 Key 走 `local` profile。

README 讲设计，这里只讲"怎么验、失败了怎么查"。

## 0. 前置检查

```bash
# 端口没被上一轮的进程占着（占着会让新进程 APPLICATION FAILED TO START，
# 而 curl 照样有响应——那响应来自旧进程，最容易误判）
lsof -nP -iTCP:8176 -sTCP:LISTEN

# Redis（可选）。连不上也能启动，只是降级内存
redis-cli -p 6379 ping
```

如果 8176 有残留进程：

```bash
ps -eo pid,command | grep "asura-ai-alibaba-1.1.0-SNAPSHOT" | grep -v grep
kill -9 <pid>
```

## 1. 启动

```bash
mvn -pl asura-ai-alibaba -am -DskipTests=true clean package

# 无 Key
java -jar asura-ai-alibaba/target/asura-ai-alibaba-1.1.0-SNAPSHOT.jar \
     --spring.profiles.active=local > /tmp/ai.log 2>&1 &

sleep 20
grep -E "存储介质|Tomcat started|Started Asura|APPLICATION FAILED" /tmp/ai.log
```

启动正常时日志里应该有两行关键信息：

```
o.a.ai.alibaba.support.ResilientStore : 存储介质: REDIS（对话记忆与向量文档持久化）
o.s.boot.tomcat.TomcatWebServer       : Tomcat started on port 8176 (http) with context path '/'
```

`存储介质: MEMORY` 也能启动，说明 Redis 没连上，后面所有数据重启即失。

## 2. 无 Key 冒烟（一条命令跑完）

```bash
B=http://localhost:8176

echo "--- health"
curl -s $B/api/health

echo; echo "--- 写入向量"
curl -s -X POST $B/api/ai/embedding/store -H 'Content-Type: application/json' \
     -d '{"texts":["北京今天天气晴","Spring Boot 自动配置","上海明天有雨"],"namespace":"smoke"}'

echo; echo "--- 检索（应只有前两条，且北京在前）"
curl -s "$B/api/ai/embedding/search?query=北京天气&namespace=smoke"

echo; echo "--- 计算器"
curl -s -X POST $B/api/ai/agent/chat/tools -H 'Content-Type: application/json' -d '{"message":"帮我算 1-2-3"}'
echo
curl -s -X POST $B/api/ai/agent/chat/tools -H 'Content-Type: application/json' -d '{"message":"计算 -5+3"}'

echo; echo "--- 接口清单"
curl -s $B/api/ai/agent/info

echo; echo "--- 状态码"
for u in "POST /api/ai/image/generate" "POST /api/ai/speech/tts" "GET /hello" "POST /api/ai/chat"; do
  m=${u%% *}; p=${u#* }
  printf "%-32s %s\n" "$m $p" \
    "$(curl -s -o /dev/null -w '%{http_code}' -X $m -H 'Content-Type: application/json' -d '{"prompt":"猫","text":"你好","message":"你好"}' $B$p)"
done
```

预期输出（实测值）：

```
--- health
{"status":"UP","service":"asura-ai-alibaba","version":"1.1.0-SNAPSHOT","dashscope":"MISSING","memoryStore":"REDIS","vectorStore":"REDIS"}

--- 写入向量
{"count":3,"namespace":"smoke"}

--- 检索（应只有前两条，且北京在前）
{"query":"北京天气","topK":5,"count":2,"results":[
  {"id":"6e4f0bd7-…","content":"北京今天天气晴","score":0.6831300510639734},
  {"id":"5dc978f4-…","content":"上海明天有雨","score":0.12598815766974242}]}

--- 计算器
{"content":"1-2-3 = -4","model":"qwen-max","totalTokens":null,"conversationId":null}
{"content":"-5+3 = -2","model":"qwen-max","totalTokens":null,"conversationId":null}

--- 状态码
POST /api/ai/image/generate      501
POST /api/ai/speech/tts          501
GET /hello                       404
POST /api/ai/chat                503
```

四个判定点：

1. `dashscope` 是 `MISSING`（local 档的正确值，不是失败）；
2. `search` 的 `count` 小于写入条数，且分数降序——**这条不过就说明检索是假的**；
3. `1-2-3` 必须是 `-4`，`-5+3` 必须是 `-2`；
4. 图像/语音 501、杂路径 404、无 Key 对话 503，都不是 200 也不是 500。

## 3. 验证"真的写进了 Redis"

```bash
docker ps --format "{{.Names}}\t{{.Ports}}" | grep 6379      # 找到占 6379 的容器
docker exec <redis-container> redis-cli --scan --pattern "*asura*"
```

应该能看到：

```
asura:vector:smoke:ids
asura:vector:smoke:doc:6e4f0bd7-…
asura:vector:smoke:doc:5dc978f4-…
```

对话记忆的 key 形如 `asura:memory:{conversationId}`，值是 JSON 数组。

如果 `/api/health` 说 `memoryStore: REDIS` 但这里扫不到 key，说明写的是另一台 Redis——本机常见情况是有多个 redis 容器，只有一个映射 `0.0.0.0:6379`，核对 `docker ps` 的端口列，不要凭容器名猜。

## 4. 本地降级验证

停掉 Redis，重启应用：

```bash
docker stop <redis-container>
java -jar asura-ai-alibaba/target/asura-ai-alibaba-1.1.0-SNAPSHOT.jar --spring.profiles.active=local > /tmp/ai-noredis.log 2>&1 &
grep "存储介质" /tmp/ai-noredis.log
# 存储介质: MEMORY（Redis 不可用，数据随进程消失）
```

接口应当全部照常工作，只有 `/api/health` 的两个存储字段变成 `MEMORY`。

运行期降级（启动时 Redis 在、中途宕机）只会打一条 WARN 然后永不回切：

```
Redis 操作失败，切换到 MEMORY 存储: ...
```

## 5. 带真实 Key 的验证（本仓库尚未实测）

以下命令**未经实测**，因为没有真实 API Key。链路是否正常、`totalTokens` 取值、`system + user` 两条消息 DashScope 是否接受，都还没有证据。

```bash
AI_DASHSCOPE_API_KEY=sk-xxxx \
java -jar asura-ai-alibaba/target/asura-ai-alibaba-1.1.0-SNAPSHOT.jar > /tmp/ai-key.log 2>&1 &

curl -s http://localhost:8176/api/health
# 期望 dashscope: CONFIGURED

curl -s -X POST http://localhost:8176/api/ai/chat -H 'Content-Type: application/json' \
     -d '{"message":"用一句话介绍你自己"}'
# 期望 content 非空、conversationId 非空、totalTokens 是正整数

# 用上一步拿到的 conversationId 续聊
curl -s -X POST http://localhost:8176/api/ai/chat/memory/<conversationId> \
     -H 'Content-Type: application/json' -d '{"message":"我刚才问了什么"}'
# 期望模型能复述上一轮
```

拿真实 Key 第一次跑时重点看三件事：`conversationId` 有没有回填、`totalTokens` 是不是 null、`/api/ai/chat/memory/{id}` 会不会因为多角色消息报 400。

## 6. 排查表

| 现象 | 原因 | 处置 |
| --- | --- | --- |
| 启动报 `NoClassDefFoundError: org/springframework/ai/chat/model/ChatModel` | `spring-ai-alibaba-dashscope` 标 optional，传递依赖没进来 | pom 里显式声明 `spring-ai-alibaba-dashscope` + `spring-ai-model` + `spring-ai-client-chat` |
| 启动报 `DashScope API key must be set` | 没配 Key 又没带 `local` profile | 加 `--spring.profiles.active=local`，或给 `AI_DASHSCOPE_API_KEY` |
| 日志 `APPLICATION FAILED TO START` 但 curl 有响应 | 8176 被旧进程占着，响应来自旧进程 | `lsof -nP -iTCP:8176 -sTCP:LISTEN`，`kill -9` 后重启 |
| `/api/health` 只有 `status/service/version` 三个字段 | 还是整改前的旧进程 | 同上，先杀干净 |
| `dashscope` 显示 `CONFIGURED` 但对话仍 503 | Key 给了但 ChatModel 没建起来 | 看启动日志里有没有 `DashScope` 相关 WARN，确认没被 `local` profile 排除掉 |
| `search` 返回条数等于写入条数、没有 `score` | 跑的是旧 jar | 重新 `clean package` |
| `memoryStore` 是 `MEMORY` | Redis 连不上或启动时不在 | 确认 6379 监听、`REDIS_HOST/PORT` 正确 |
| `memoryStore` 是 `REDIS` 但重启后记忆没了 | 写到别的 Redis 实例 | 第 3 节的 `--scan` 核对 key 落点 |
| 计算返回"没有从消息里找到可计算的表达式" | 消息里没有算式 | 用 `帮我算 1-2-3` 这种带算式的说法 |
| 计算返回"无法计算 …：除数为零" | 表达式含 `/0` | 预期行为 |
| `/api/ai/image/generate` 返回 501 | 图像功能未实现 | 预期行为，不是故障 |