-- 2026-12-05 performance indexes
-- Low-traffic, single-instance deployment. All statements are idempotent and safe to rerun.
-- Keep this file in both scripts/prepare-release.sh and scripts/deploy-current-server.sh.

SET @db := DATABASE();

-- Recipe list: visibility + deleted_at + created_at, and owner/creator/kitchen access paths.
SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = @db AND table_name = 'recipe' AND index_name = 'idx_recipe_feed') = 0,
  'ALTER TABLE recipe ADD INDEX idx_recipe_feed (deleted_at, visibility, created_at)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = @db AND table_name = 'recipe' AND index_name = 'idx_recipe_owner_group') = 0,
  'ALTER TABLE recipe ADD INDEX idx_recipe_owner_group (owner_group_id, deleted_at)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = @db AND table_name = 'recipe' AND index_name = 'idx_recipe_creator_deleted') = 0,
  'ALTER TABLE recipe ADD INDEX idx_recipe_creator_deleted (creator_id, deleted_at)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = @db AND table_name = 'recipe' AND index_name = 'idx_recipe_kitchen_deleted') = 0,
  'ALTER TABLE recipe ADD INDEX idx_recipe_kitchen_deleted (kitchen_id, deleted_at, created_at)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Meal plan list by kitchen.
SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = @db AND table_name = 'meal_arrangement' AND index_name = 'idx_meal_kitchen_updated') = 0,
  'ALTER TABLE meal_arrangement ADD INDEX idx_meal_kitchen_updated (kitchen_id, updated_at)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Group chat already has idx_group_cursor(group_id,id) from an earlier migration.

-- Media reference checks.
SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = @db AND table_name = 'recipe_image' AND index_name = 'idx_recipe_image_url') = 0,
  'ALTER TABLE recipe_image ADD INDEX idx_recipe_image_url (url)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = @db AND table_name = 'cooking_step' AND index_name = 'idx_cooking_step_image') = 0,
  'ALTER TABLE cooking_step ADD INDEX idx_cooking_step_image (image)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = @db AND table_name = 'external_recipe' AND index_name = 'idx_external_recipe_thumbnail') = 0,
  'ALTER TABLE external_recipe ADD INDEX idx_external_recipe_thumbnail (thumbnail(191))',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = @db AND table_name = 'fridge_item' AND index_name = 'idx_fridge_item_image') = 0,
  'ALTER TABLE fridge_item ADD INDEX idx_fridge_item_image (image_url)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
