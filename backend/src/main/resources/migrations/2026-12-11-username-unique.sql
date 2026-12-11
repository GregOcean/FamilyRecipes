-- 用户名唯一索引：彻底去掉“同名多行 → 登录逐个 BCrypt 试密码”的性能与枚举隐患。
-- 可重复执行：先给重复用户名加 id 后缀（保留最小 id 的那行原样），再加唯一索引。

UPDATE `user` u
  JOIN (
        SELECT id, ROW_NUMBER() OVER (PARTITION BY username ORDER BY id) AS rn
          FROM `user`
       ) d ON d.id = u.id
   SET u.username = CONCAT(LEFT(u.username, 40), '_', u.id)
 WHERE d.rn > 1;

SET @fr_uk := (SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = 'user'
                  AND index_name = 'uk_user_username');
SET @fr_sql := IF(@fr_uk = 0,
  'ALTER TABLE `user` ADD UNIQUE KEY uk_user_username(username)',
  'SELECT 1');
PREPARE fr_stmt FROM @fr_sql;
EXECUTE fr_stmt;
DEALLOCATE PREPARE fr_stmt;
