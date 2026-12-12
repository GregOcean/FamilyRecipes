-- 用户批量导入记录：一行一条导入结果，方便回看/跳转到菜谱继续修改。
CREATE TABLE IF NOT EXISTS `import_history` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `user_id` BIGINT NOT NULL,
    `kitchen_id` BIGINT NULL,
    `batch_id` VARCHAR(36) NOT NULL,
    `format` VARCHAR(20) NOT NULL DEFAULT 'json',
    `source_name` VARCHAR(255) NULL,
    `fingerprint` VARCHAR(64) NOT NULL,
    `recipe_id` BIGINT NULL,
    `name` VARCHAR(100) NOT NULL,
    `status` VARCHAR(20) NOT NULL DEFAULT 'imported',
    `error` VARCHAR(500) NULL,
    `raw_json` JSON NULL,
    `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    `updated_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY `idx_import_user_time` (`user_id`, `created_at`),
    KEY `idx_import_batch` (`batch_id`),
    KEY `idx_import_fingerprint` (`user_id`, `fingerprint`),
    KEY `idx_import_recipe` (`recipe_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户批量导入历史';
