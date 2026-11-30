CREATE TABLE IF NOT EXISTS user_preference (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 user_id BIGINT NOT NULL,
 kind VARCHAR(16) NOT NULL,
 ingredient_id BIGINT NULL,
 ingredient_name VARCHAR(100) NOT NULL DEFAULT '',
 note VARCHAR(500) NOT NULL DEFAULT '',
 recipe_id BIGINT NULL,
 recipe_name VARCHAR(200) NOT NULL DEFAULT '',
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 INDEX idx_preference_user(user_id,kind,created_at),
 INDEX idx_preference_recipe(user_id,recipe_id),
 CONSTRAINT fk_preference_user FOREIGN KEY(user_id) REFERENCES user(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
