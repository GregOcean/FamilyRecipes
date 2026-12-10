-- 菜谱直接分享给某位好友，接收方在「分享给我的」里可以看到。
CREATE TABLE IF NOT EXISTS recipe_user_share (
  recipe_id BIGINT NOT NULL,
  from_user BIGINT NOT NULL,
  to_user BIGINT NOT NULL,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (recipe_id, to_user),
  INDEX idx_recipe_user_share_to (to_user)
);
