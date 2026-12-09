-- 菜谱公开快照。可重复执行。
CREATE TABLE IF NOT EXISTS recipe_share (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 recipe_id BIGINT NOT NULL,
 created_by BIGINT NOT NULL,
 token VARCHAR(64) NOT NULL,
 payload JSON NOT NULL,
 expires_at DATETIME NOT NULL,
 revoked_at DATETIME NULL,
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 UNIQUE KEY uk_recipe_share_token(token),
 INDEX idx_recipe_share_owner(recipe_id, created_by, revoked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 兼容已存在旧表：补列、回填历史链接的有效期，再收紧为 NOT NULL。
SET @has_expires_at := (
 SELECT COUNT(*) FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'recipe_share' AND column_name = 'expires_at');
SET @ddl := IF(@has_expires_at = 0,
 'ALTER TABLE recipe_share ADD COLUMN expires_at DATETIME NULL AFTER payload',
 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
UPDATE recipe_share SET expires_at = TIMESTAMPADD(DAY, 30, created_at) WHERE expires_at IS NULL;
ALTER TABLE recipe_share MODIFY expires_at DATETIME NOT NULL;
