-- 幂等种子数据：同一内存库被多个测试上下文复用时不会撞唯一键
INSERT INTO product (id, name, stock)
SELECT 1, '机械键盘', 5
 WHERE NOT EXISTS (SELECT 1 FROM product WHERE id = 1);

INSERT INTO product (id, name, stock)
SELECT 2, '已售罄的显示器', 0
 WHERE NOT EXISTS (SELECT 1 FROM product WHERE id = 2);

INSERT INTO app_user (id, username, display_name)
SELECT 1, 'alice', 'Alice'
 WHERE NOT EXISTS (SELECT 1 FROM app_user WHERE id = 1);
