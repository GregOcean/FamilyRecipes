-- 用户问题反馈与 Bug Report 表（可重复执行）
CREATE TABLE IF NOT EXISTS `user_feedback` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `user_id` BIGINT NULL COMMENT '提交用户ID（未登录访客可为空）',
    `category` VARCHAR(24) NOT NULL DEFAULT 'bug' COMMENT 'bug / suggestion / other',
    `content` TEXT NOT NULL COMMENT '反馈正文',
    `images_json` TEXT NULL COMMENT '附图URL数组JSON',
    `contact` VARCHAR(120) NULL COMMENT '联系邮箱或方式',
    `app_version` VARCHAR(40) NULL COMMENT 'App版本号',
    `device_info` VARCHAR(160) NULL COMMENT '设备型号与系统版本',
    `status` VARCHAR(20) NOT NULL DEFAULT 'open' COMMENT 'open / resolved',
    `admin_reply` TEXT NULL COMMENT '管理员回复或处理说明',
    `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    `updated_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY `idx_feedback_user_time` (`user_id`, `created_at`),
    KEY `idx_feedback_status_time` (`status`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户问题反馈与Bug上报';
