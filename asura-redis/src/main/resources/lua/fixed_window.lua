-- 固定窗口限流：INCR + 首次设置过期，两个动作在 Lua 里原子完成
-- 返回值：{当前计数, 剩余存活毫秒}
-- 注意：不要拆成 Java 里 INCR 后再 EXPIRE，中间宕机会产生永不过期的 key

local current = redis.call('INCR', KEYS[1])
if current == 1 then
    redis.call('PEXPIRE', KEYS[1], ARGV[1])
end
local ttl = redis.call('PTTL', KEYS[1])
if ttl < 0 then
    redis.call('PEXPIRE', KEYS[1], ARGV[1])
    ttl = tonumber(ARGV[1])
end
return {current, ttl}