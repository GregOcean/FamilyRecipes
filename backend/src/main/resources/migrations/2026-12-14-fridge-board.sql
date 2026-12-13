-- 冰箱门磁贴板与厨房手写公告板（可重复执行）
SET @has_meal_ink := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'meal_arrangement' AND column_name = 'ink_color'
);
SET @ddl_meal_ink := IF(@has_meal_ink = 0,
  'ALTER TABLE meal_arrangement ADD COLUMN ink_color VARCHAR(16) NULL COMMENT ''白板笔颜色标识'' AFTER meal',
  'DO 0'
);
PREPARE stmt_meal_ink FROM @ddl_meal_ink; EXECUTE stmt_meal_ink; DEALLOCATE PREPARE stmt_meal_ink;

CREATE TABLE IF NOT EXISTS `kitchen_memo` (
    `kitchen_id` BIGINT PRIMARY KEY COMMENT '所属厨房ID',
    `content` TEXT NOT NULL COMMENT '公告板纯文本内容',
    `spans_json` TEXT NULL COMMENT '分段白板笔颜色标记JSON',
    `pen_key` VARCHAR(20) NOT NULL DEFAULT 'charcoal' COMMENT '默认笔色key',
    `updated_by` BIGINT NULL COMMENT '最后编辑人ID',
    `updated_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='冰箱门手写公告板';
