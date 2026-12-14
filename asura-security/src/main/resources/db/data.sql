-- 种子数据用 "INSERT ... SELECT ... WHERE NOT EXISTS" 保持幂等：
-- 同一个真实库被应用启动、多个测试上下文复用时，重复执行不会撞唯一键
-- （MySQL 没有 H2 那种"换进程就干净"的特性）。
-- 两个账号的明文密码都是 password123，哈希由 BCrypt(cost=10) 生成。

INSERT INTO roles (name, description)
SELECT 'ROLE_USER', '普通用户'
 WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'ROLE_USER');

INSERT INTO roles (name, description)
SELECT 'ROLE_ADMIN', '管理员'
 WHERE NOT EXISTS (SELECT 1 FROM roles WHERE name = 'ROLE_ADMIN');

INSERT INTO users (username, password, email, full_name, enabled)
SELECT 'alice', '$2a$10$WU9Udsi0yAU3YmYXcUmZsuFUpa5q2P6cYqbzYKQ0Jej4/YhhpXKVq',
       'alice@example.com', 'Alice', TRUE
 WHERE NOT EXISTS (SELECT 1 FROM users WHERE username = 'alice');

INSERT INTO users (username, password, email, full_name, enabled)
SELECT 'admin', '$2a$10$zH4J5W6gT50QXYjerGW.6ebIR5RHoHwt.k4nHDO8ar8Kvocy5vXMu',
       'admin@example.com', 'Administrator', TRUE
 WHERE NOT EXISTS (SELECT 1 FROM users WHERE username = 'admin');

-- 被禁用的账号：用来演示"凭据正确但不可用"是 403
INSERT INTO users (username, password, email, full_name, enabled)
SELECT 'bob', '$2a$10$WU9Udsi0yAU3YmYXcUmZsuFUpa5q2P6cYqbzYKQ0Jej4/YhhpXKVq',
       'bob@example.com', 'Bob', FALSE
 WHERE NOT EXISTS (SELECT 1 FROM users WHERE username = 'bob');

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id FROM users u, roles r
 WHERE u.username = 'alice' AND r.name = 'ROLE_USER'
   AND NOT EXISTS (SELECT 1 FROM user_roles ur WHERE ur.user_id = u.id AND ur.role_id = r.id);

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id FROM users u, roles r
 WHERE u.username = 'admin' AND r.name = 'ROLE_ADMIN'
   AND NOT EXISTS (SELECT 1 FROM user_roles ur WHERE ur.user_id = u.id AND ur.role_id = r.id);

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id FROM users u, roles r
 WHERE u.username = 'bob' AND r.name = 'ROLE_USER'
   AND NOT EXISTS (SELECT 1 FROM user_roles ur WHERE ur.user_id = u.id AND ur.role_id = r.id);
