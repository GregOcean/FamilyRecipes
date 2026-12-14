-- iOS 16.4+ / Web 主屏幕 PWA 离线锁屏推送（Web Push VAPID 密钥与设备订阅表，幂等可重跑）

CREATE TABLE IF NOT EXISTS `web_push_vapid_key` (
    `id` INT PRIMARY KEY,
    `public_key` VARCHAR(120) NOT NULL COMMENT 'Base64URL 65字节未压缩 P-256 公钥',
    `private_pkcs8` TEXT NOT NULL COMMENT 'Base64 PKCS#8 P-256 私钥',
    `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Web Push VAPID 服务端密钥';

CREATE TABLE IF NOT EXISTS `web_push_subscription` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `user_id` BIGINT NOT NULL,
    `endpoint` VARCHAR(700) NOT NULL,
    `endpoint_hash` CHAR(64) NOT NULL,
    `p256dh` VARCHAR(160) NOT NULL,
    `auth` VARCHAR(80) NOT NULL,
    `user_agent` VARCHAR(200) NULL,
    `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    `updated_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY `uk_push_endpoint` (`endpoint_hash`),
    KEY `idx_push_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Web Push 浏览器/iOS 主屏幕订阅表';
