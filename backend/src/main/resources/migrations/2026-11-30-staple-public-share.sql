SET @q = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='kitchen_staple' AND column_name='public_token')=0,'ALTER TABLE kitchen_staple ADD COLUMN public_token VARCHAR(64) NULL','SELECT 1');
PREPARE q FROM @q; EXECUTE q; DEALLOCATE PREPARE q;
SET @q = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='kitchen_staple' AND index_name='idx_staple_public_token')=0,'ALTER TABLE kitchen_staple ADD UNIQUE KEY idx_staple_public_token(public_token)','SELECT 1');
PREPARE q FROM @q; EXECUTE q; DEALLOCATE PREPARE q;
