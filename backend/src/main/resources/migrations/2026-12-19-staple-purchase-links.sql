-- 厨房常备用品新增「外卖 / 店铺 / 网购链接」字段（幂等可重复执行）
SET @q = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema = DATABASE() AND table_name = 'kitchen_staple' AND column_name = 'purchase_links') = 0,
  'ALTER TABLE kitchen_staple ADD COLUMN purchase_links JSON NULL AFTER images',
  'SELECT 1'
);
PREPARE s FROM @q;
EXECUTE s;
DEALLOCATE PREPARE s;
