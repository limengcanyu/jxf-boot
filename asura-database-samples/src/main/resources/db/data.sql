-- 种子数据：id 从 1 开始，应用侧生成的主键从 1000 起，两者不会撞
INSERT INTO sys_user (id, name, age, email)
VALUES (1, 'Jone', 18, 'jone@example.com'),
       (2, 'Jack', 20, 'jack@example.com'),
       (3, 'Tom', 28, 'tom@example.com');
