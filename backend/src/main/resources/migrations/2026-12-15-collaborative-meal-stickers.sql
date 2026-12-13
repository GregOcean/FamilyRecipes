-- 冰箱点菜贴多人协同、同餐唯一合并与备菜响应人状态（可重复执行）
SET @has_responder_id := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'meal_arrangement' AND column_name = 'responder_id'
);
SET @ddl_resp_id := IF(@has_responder_id = 0,
  'ALTER TABLE meal_arrangement ADD COLUMN responder_id BIGINT NULL COMMENT ''认领备菜人ID'' AFTER ink_color',
  'DO 0'
);
PREPARE stmt_resp_id FROM @ddl_resp_id; EXECUTE stmt_resp_id; DEALLOCATE PREPARE stmt_resp_id;

SET @has_responder_name := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'meal_arrangement' AND column_name = 'responder_name'
);
SET @ddl_resp_name := IF(@has_responder_name = 0,
  'ALTER TABLE meal_arrangement ADD COLUMN responder_name VARCHAR(60) NULL COMMENT ''认领备菜人显示名'' AFTER responder_id',
  'DO 0'
);
PREPARE stmt_resp_name FROM @ddl_resp_name; EXECUTE stmt_resp_name; DEALLOCATE PREPARE stmt_resp_name;

SET @has_slot_idx := (
  SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema = DATABASE() AND table_name = 'meal_arrangement' AND index_name = 'idx_meal_kitchen_slot'
);
SET @ddl_slot_idx := IF(@has_slot_idx = 0,
  'CREATE INDEX idx_meal_kitchen_slot ON meal_arrangement(kitchen_id, meal_date, meal)',
  'DO 0'
);
PREPARE stmt_slot_idx FROM @ddl_slot_idx; EXECUTE stmt_slot_idx; DEALLOCATE PREPARE stmt_slot_idx;

-- 确保每张冰箱贴对所属厨房的群成员天然可见，且贴上共享冰箱的菜谱对同厨房成员自动可读
INSERT IGNORE INTO meal_share(meal_id, group_id)
SELECT m.id, k.group_id
FROM meal_arrangement m
JOIN kitchen k ON k.id = m.kitchen_id
WHERE k.group_id IS NOT NULL;
