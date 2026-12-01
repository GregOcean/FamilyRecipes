-- 24-hour restore windows and public preference sharing.
SET @q = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='recipe' AND column_name='deleted_at')=0,'ALTER TABLE recipe ADD COLUMN deleted_at DATETIME NULL','SELECT 1');
PREPARE stmt FROM @q; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @q = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='user_preference' AND column_name='deleted_at')=0,'ALTER TABLE user_preference ADD COLUMN deleted_at DATETIME NULL','SELECT 1');
PREPARE stmt FROM @q; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @q = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='kitchen_staple' AND column_name='deleted_at')=0,'ALTER TABLE kitchen_staple ADD COLUMN deleted_at DATETIME NULL','SELECT 1');
PREPARE stmt FROM @q; EXECUTE stmt; DEALLOCATE PREPARE stmt;
CREATE TABLE IF NOT EXISTS public_preference_share (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 owner_id BIGINT NOT NULL,
 token VARCHAR(64) NOT NULL,
 payload JSON NOT NULL,
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 UNIQUE KEY uk_preference_share_token(token),
 INDEX idx_preference_share_owner(owner_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
