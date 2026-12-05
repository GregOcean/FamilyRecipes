-- 群主代成员记录喜好与忌口；默认允许，可按群关闭。可重复执行。
SET @fr_group_pref_exists := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'group_chat'
    AND column_name = 'allow_member_preferences'
);
SET @fr_group_pref_ddl := IF(
  @fr_group_pref_exists = 0,
  'ALTER TABLE group_chat ADD COLUMN allow_member_preferences TINYINT(1) NOT NULL DEFAULT 1 COMMENT ''允许群主代成员记录偏好'' AFTER description',
  'SELECT 1'
);
PREPARE fr_group_pref_stmt FROM @fr_group_pref_ddl;
EXECUTE fr_group_pref_stmt;
DEALLOCATE PREPARE fr_group_pref_stmt;

SET @fr_pref_author_exists := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'user_preference'
    AND column_name = 'author_id'
);
SET @fr_pref_author_ddl := IF(
  @fr_pref_author_exists = 0,
  'ALTER TABLE user_preference ADD COLUMN author_id BIGINT NULL COMMENT ''记录人；空表示本人'' AFTER user_id, ADD COLUMN group_id BIGINT NULL COMMENT ''代记录所属群'' AFTER author_id',
  'SELECT 1'
);
PREPARE fr_pref_author_stmt FROM @fr_pref_author_ddl;
EXECUTE fr_pref_author_stmt;
DEALLOCATE PREPARE fr_pref_author_stmt;

SET @fr_pref_group_exists := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'user_preference'
    AND column_name = 'group_id'
);
SET @fr_pref_group_ddl := IF(
  @fr_pref_group_exists = 0,
  'ALTER TABLE user_preference ADD COLUMN group_id BIGINT NULL COMMENT ''代记录所属群'' AFTER author_id',
  'SELECT 1'
);
PREPARE fr_pref_group_stmt FROM @fr_pref_group_ddl;
EXECUTE fr_pref_group_stmt;
DEALLOCATE PREPARE fr_pref_group_stmt;

SET @fr_pref_author_index_exists := (
  SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema = DATABASE() AND table_name = 'user_preference'
    AND index_name = 'idx_preference_author_group'
);
SET @fr_pref_author_index_ddl := IF(
  @fr_pref_author_index_exists = 0,
  'ALTER TABLE user_preference ADD INDEX idx_preference_author_group(author_id,group_id,user_id)',
  'SELECT 1'
);
PREPARE fr_pref_author_index_stmt FROM @fr_pref_author_index_ddl;
EXECUTE fr_pref_author_index_stmt;
DEALLOCATE PREPARE fr_pref_author_index_stmt;
