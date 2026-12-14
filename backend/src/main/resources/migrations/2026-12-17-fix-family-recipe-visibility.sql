-- 修复家庭群菜谱可见性：
-- 1. 补齐历史 recipe 行缺失的 owner_group_id（从所属 kitchen.group_id 同步）
-- 2. 历史已由创建者代同群家人标记“喜欢/爱吃”（user_recipe_like）但因落入私人厨房或 private 导致对方不可见的菜谱，自动补齐对被标记家人的可见授权

UPDATE recipe r
  JOIN kitchen k ON k.id = r.kitchen_id
   SET r.owner_group_id = k.group_id
 WHERE r.owner_group_id IS NULL
   AND k.group_id IS NOT NULL;

INSERT IGNORE INTO recipe_user_share(recipe_id, from_user, to_user)
SELECT DISTINCT l.recipe_id, r.creator_id, l.user_id
  FROM user_recipe_like l
  JOIN recipe r ON r.id = l.recipe_id
 WHERE r.deleted_at IS NULL
   AND r.creator_id IS NOT NULL
   AND l.user_id <> r.creator_id
   AND EXISTS (
       SELECT 1
         FROM group_member gm1
         JOIN group_member gm2 ON gm2.group_id = gm1.group_id
        WHERE gm1.user_id = r.creator_id
          AND gm2.user_id = l.user_id
   );
