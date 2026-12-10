-- 1.1.3：个人空间群、消息撤回、成就徽章
ALTER TABLE group_chat ADD COLUMN personal TINYINT(1) NOT NULL DEFAULT 0 COMMENT '个人空间（仅自己，不可加人）';
-- 内测期硬修复：历史默认群若已被拉进别人，直接把其他成员移出，收回为个人空间。
-- （群和聊天记录保留，被移出的账号只是不再是成员；后续想组家庭群请另建群。）
DELETE gm FROM group_member gm
  JOIN group_chat g ON g.id = gm.group_id
 WHERE g.creator_id = g.manager_id
   AND g.name IN ('我的厨房群', 'My kitchen group')
   AND gm.user_id <> g.manager_id;

UPDATE group_chat SET personal = 1, max_members = 1, member_count = 1
 WHERE creator_id = manager_id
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
