-- AI 模型单价配置与用户级 Agent Token / 费用明细账本（可重复执行）
SET @has_in_price := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'ai_provider' AND column_name = 'input_price_per_million'
);
SET @ddl_in := IF(@has_in_price = 0,
  'ALTER TABLE ai_provider ADD COLUMN input_price_per_million DECIMAL(10,4) NOT NULL DEFAULT 0.0000 COMMENT ''每百万输入Token单价(元)'' AFTER thinking_type',
  'DO 0'
);
PREPARE stmt_in FROM @ddl_in; EXECUTE stmt_in; DEALLOCATE PREPARE stmt_in;

SET @has_out_price := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'ai_provider' AND column_name = 'output_price_per_million'
);
SET @ddl_out := IF(@has_out_price = 0,
  'ALTER TABLE ai_provider ADD COLUMN output_price_per_million DECIMAL(10,4) NOT NULL DEFAULT 0.0000 COMMENT ''每百万输出Token单价(元)'' AFTER input_price_per_million',
  'DO 0'
);
PREPARE stmt_out FROM @ddl_out; EXECUTE stmt_out; DEALLOCATE PREPARE stmt_out;

CREATE TABLE IF NOT EXISTS `ai_usage_log` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `user_id` BIGINT NULL COMMENT '触发调用的用户ID',
    `feature` VARCHAR(40) NOT NULL COMMENT '功能项：recipe_agent / receipt_text / receipt_vision / item_vision / chat_translate',
    `route` VARCHAR(40) NOT NULL DEFAULT '',
    `provider_name` VARCHAR(80) NOT NULL DEFAULT '',
    `model` VARCHAR(100) NOT NULL DEFAULT '',
    `prompt_tokens` INT NOT NULL DEFAULT 0,
    `completion_tokens` INT NOT NULL DEFAULT 0,
    `total_tokens` INT NOT NULL DEFAULT 0,
    `estimated_cost` DECIMAL(12, 6) NOT NULL DEFAULT 0.000000 COMMENT '估算费用（元）',
    `currency` VARCHAR(8) NOT NULL DEFAULT 'CNY',
    `latency_ms` INT NOT NULL DEFAULT 0,
    `status` VARCHAR(16) NOT NULL DEFAULT 'ok',
    `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    KEY `idx_ai_usage_user_time` (`user_id`, `created_at`),
    KEY `idx_ai_usage_feature_time` (`feature`, `created_at`),
    KEY `idx_ai_usage_time` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户级AI Agent Token与费用账本';
