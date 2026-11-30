CREATE TABLE IF NOT EXISTS user_tag (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 group_id BIGINT NOT NULL,
 target_user_id BIGINT NOT NULL,
 author_id BIGINT NOT NULL,
 text VARCHAR(40) NOT NULL,
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 UNIQUE KEY uk_user_tag(group_id,target_user_id,author_id,text),
 INDEX idx_user_tag_target(target_user_id,created_at),
 INDEX idx_user_tag_group(group_id),
 CONSTRAINT fk_user_tag_group FOREIGN KEY(group_id) REFERENCES group_chat(id) ON DELETE CASCADE,
 CONSTRAINT fk_user_tag_target FOREIGN KEY(target_user_id) REFERENCES user(id) ON DELETE CASCADE,
 CONSTRAINT fk_user_tag_author FOREIGN KEY(author_id) REFERENCES user(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
