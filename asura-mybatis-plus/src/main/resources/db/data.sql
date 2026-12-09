DELETE FROM t_audit_log;
DELETE FROM t_address;
DELETE FROM t_user;

INSERT INTO t_user (id, username, age, email, status, version, deleted, created_at, updated_at) VALUES
(1, 'alice', 28, 'alice@example.com', 'ACTIVE', 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
(2, 'bob', 34, 'bob@example.com', 'ACTIVE', 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
(3, 'carol', 41, 'carol@example.com', 'DISABLED', 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

INSERT INTO t_address (id, user_id, receiver, phone, detail, created_at, updated_at) VALUES
(11, 1, '爱丽丝', '13800138001', '浙江省杭州市西湖区文三路 100 号', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
(12, 1, '爱丽丝（公司）', '13800138001', '浙江省杭州市余杭区文一西路 969 号', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
(13, 2, '鲍勃', '13800138002', '江苏省南京市鼓楼区中山路 8 号', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
