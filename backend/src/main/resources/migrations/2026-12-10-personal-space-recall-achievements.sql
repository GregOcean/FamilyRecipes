-- 1.1.3：个人空间群、消息撤回、成就徽章
ALTER TABLE group_chat ADD COLUMN personal TINYINT(1) NOT NULL DEFAULT 0 COMMENT '个人空间（仅自己，不可加人）';
UPDATE group_chat SET personal = 1, max_members = 1
 WHERE member_count = 1
   AND creator_id = manager_id
   AND name IN ('我的厨房群', 'My kitchen group');

ALTER TABLE message ADD COLUMN recalled_at TIMESTAMP NULL DEFAULT NULL COMMENT '撤回时间';

CREATE TABLE IF NOT EXISTS user_achievement (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    code VARCHAR(40) NOT NULL,
    unlocked_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    seen TINYINT(1) NOT NULL DEFAULT 0,
    UNIQUE KEY uk_user_code (user_id, code),
    INDEX idx_user (user_id),
    FOREIGN KEY (user_id) REFERENCES user (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户成就徽章';
