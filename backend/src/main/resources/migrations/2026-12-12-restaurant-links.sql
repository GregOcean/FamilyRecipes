-- 菜谱关联的外部饭店/外卖网页链接：与公开做法外链分离，仅自己、好友及同群成员可见。
CREATE TABLE IF NOT EXISTS `recipe_restaurant_link` (
    `id` BIGINT PRIMARY KEY AUTO_INCREMENT,
    `recipe_id` BIGINT NOT NULL COMMENT '关联的菜谱ID',
    `title` VARCHAR(200) NOT NULL COMMENT '饭店或菜品名称',
    `url` VARCHAR(1000) NOT NULL COMMENT '外部饭店或外卖网页链接',
    `source` VARCHAR(50) NULL COMMENT '来源平台',
    `notes` VARCHAR(2000) NULL COMMENT '备注',
    `sort_order` INT NOT NULL DEFAULT 0,
    `added_by` BIGINT NOT NULL,
    `created_at` TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    KEY `idx_restaurant_link_recipe` (`recipe_id`, `sort_order`, `id`),
    CONSTRAINT `fk_restaurant_link_recipe` FOREIGN KEY (`recipe_id`) REFERENCES `recipe` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜谱关联的外部饭店/外卖链接（仅自己、好友、同群成员可见）';
