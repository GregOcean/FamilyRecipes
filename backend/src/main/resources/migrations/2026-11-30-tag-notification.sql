CREATE TABLE IF NOT EXISTS user_tag_notification (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 recipient_id BIGINT NOT NULL,
 actor_id BIGINT NOT NULL,
 tag_id BIGINT NOT NULL,
 group_id BIGINT NOT NULL,
 tag_text VARCHAR(40) NOT NULL,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 read_at TIMESTAMP NULL,
 UNIQUE KEY one_tag_notice (recipient_id,tag_id),
 INDEX recipient_unread (recipient_id,read_at,id),
 FOREIGN KEY (recipient_id) REFERENCES `user`(id) ON DELETE CASCADE,
 FOREIGN KEY (actor_id) REFERENCES `user`(id) ON DELETE CASCADE,
 FOREIGN KEY (tag_id) REFERENCES user_tag(id) ON DELETE CASCADE,
 FOREIGN KEY (group_id) REFERENCES group_chat(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
