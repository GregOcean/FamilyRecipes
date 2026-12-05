-- 菜谱“喜欢”与收藏分离；可重复执行。
SET @fr_like_count_exists := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE()
    AND table_name = 'recipe'
    AND column_name = 'like_count'
);
SET @fr_like_count_ddl := IF(
  @fr_like_count_exists = 0,
  'ALTER TABLE recipe ADD COLUMN like_count INT NOT NULL DEFAULT 0 COMMENT ''喜欢次数'' AFTER favorite_count',
  'SELECT 1'
);
PREPARE fr_like_count_stmt FROM @fr_like_count_ddl;
EXECUTE fr_like_count_stmt;
DEALLOCATE PREPARE fr_like_count_stmt;

CREATE TABLE IF NOT EXISTS user_recipe_like (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 user_id BIGINT NOT NULL,
 recipe_id BIGINT NOT NULL,
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 UNIQUE KEY uk_user_recipe(user_id,recipe_id),
 INDEX idx_recipe(recipe_id),
 INDEX idx_user_created(user_id,created_at),
 CONSTRAINT fk_recipe_like_user FOREIGN KEY(user_id) REFERENCES user(id) ON DELETE CASCADE,
 CONSTRAINT fk_recipe_like_recipe FOREIGN KEY(recipe_id) REFERENCES recipe(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
