-- 示例账号，密码均为 pass123（BCrypt）；生产环境请勿使用
INSERT IGNORE INTO users (username, password, enabled) VALUES
 ('admin',    '{bcrypt}$2a$10$foKpnNnA6wpK2MXZKocyMeWtZ2MVpWA.LJnPOM6t.Y9I/G2TKVasy', TRUE),
 ('manager',  '{bcrypt}$2a$10$foKpnNnA6wpK2MXZKocyMeWtZ2MVpWA.LJnPOM6t.Y9I/G2TKVasy', TRUE),
 ('director', '{bcrypt}$2a$10$foKpnNnA6wpK2MXZKocyMeWtZ2MVpWA.LJnPOM6t.Y9I/G2TKVasy', TRUE),
 ('worker',   '{bcrypt}$2a$10$foKpnNnA6wpK2MXZKocyMeWtZ2MVpWA.LJnPOM6t.Y9I/G2TKVasy', TRUE);

INSERT IGNORE INTO authorities (username, authority) VALUES
 ('admin',    'ROLE_WORKFLOW_ADMIN'),
 ('admin',    'ROLE_WORKFLOW_USER'),
 ('manager',  'ROLE_WORKFLOW_USER'),
 ('director', 'ROLE_WORKFLOW_USER'),
 ('worker',   'ROLE_WORKFLOW_USER');
