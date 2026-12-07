-- 示例账号，密码均为 pass123（BCrypt）；生产环境请勿使用
INSERT INTO users (username, password, enabled) VALUES
 ('admin',    '{bcrypt}$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', TRUE),
 ('manager',  '{bcrypt}$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', TRUE),
 ('director', '{bcrypt}$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', TRUE),
 ('worker',   '{bcrypt}$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', TRUE);

INSERT INTO authorities (username, authority) VALUES
 ('admin',    'ROLE_WORKFLOW_ADMIN'),
 ('admin',    'ROLE_WORKFLOW_USER'),
 ('manager',  'ROLE_WORKFLOW_USER'),
 ('director', 'ROLE_WORKFLOW_USER'),
 ('worker',   'ROLE_WORKFLOW_USER');
