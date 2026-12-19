-- 每次建库都会重跑，先删后插保证幂等（内存库，脚本成本可忽略）
DELETE FROM t_order_item;
DELETE FROM t_order;
DELETE FROM t_inventory;
DELETE FROM t_user;

INSERT INTO t_user (id, username, email, phone_country_code, phone_number,
                    address_province, address_city, address_district, address_detail, address_zip_code,
                    enabled, version, created_at, updated_at) VALUES
('u1', 'alice', 'alice@example.com', '+86', '13800138001', '浙江省', '杭州市', '西湖区', '文三路 100 号', '310000',
 TRUE, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('u2', 'bob', 'bob@example.com', '+86', '13800138002', '江苏省', '南京市', '鼓楼区', '中山路 8 号', '210000',
 TRUE, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

INSERT INTO t_inventory (id, product_id, product_name, unit_price, quantity, reserved_quantity,
                         version, created_at, updated_at) VALUES
('i1', 'p1', '机械键盘', 399.00, 5, 0, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('i2', 'p2', '显示器', 1299.00, 0, 0, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('i3', 'p3', '鼠标', 99.00, 100, 0, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
