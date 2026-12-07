# asura-hutool

Hutool 5.8 在生产里最常用的几件事：发号、脱敏、校验、对称加密、JSON 序列化。

| 能力 | API | 示例接口 |
| --- | --- | --- |
| 雪花 ID | `IdUtil.getSnowflake(workerId, datacenterId)` | `GET /hutool/order-no` |
| 脱敏 | `DesensitizedUtil.mobilePhone` / `idCardNum` | `GET /hutool/mask?mobile=13812345678` |
| 格式校验 | `Validator.isMobile` / `isEmail` | `GET /hutool/validate?value=13812345678` |
| AES 加解密 | `SecureUtil.aes(key)` | `GET /hutool/crypto?text=hello` |
| JSON | `JSONUtil.toJsonStr(pojo)` | `GET /hutool/summary?orderNo=SO1&mobile=13812345678` |
| 日期 | `DateUtil.parse` / `DateUtil.between` | `GET /hutool/days?start=2026-12-01&end=2026-12-07` |

## 使用要点

- **Snowflake 的 workerId/datacenterId 必须全局唯一**。示例固定 `1/1` 只能单机跑；多实例部署要从配置或注册中心取值，否则会发出重复 ID。
- **AES 密钥必须是 16/24/32 字节**。构造函数里做长度校验，配置错了启动就失败，不要等到线上第一次加密才报错。示例用 `ASURA_HUTOOL_AES_KEY` 环境变量注入。
- **`SecureUtil.aes(byte[])` 是 ECB 模式**，相同明文得到相同密文，适合字段级加密，不适合需要语义安全的场景；需要 IV 请手工构造 `AES(Mode.CBC, Padding.PKCS5Padding, key, iv)`。
- **`JSONUtil` 只认 JavaBean 的 getter**。record 只有 `name()` 访问器，会被序列化成 `{}`；交给 Hutool 序列化的对象要用普通 POJO（本模块的 `OrderSummary`）。
- `hutool-all` 体积较大，如果只需单个能力，生产上可按模块引入 `hutool-core`、`hutool-crypto` 等。

## 版本

5.8.48（由 `asura-bom` 统一管理）。Hutool 6 的包名与 API 有 breaking change，升级前先看官方迁移说明。

## 测试

```bash
mvn -pl asura-hutool -am test
```

纯单元测试 7 条：发号唯一性、脱敏、校验、AES 往返、JSON 字段、日期差、非法密钥长度。
