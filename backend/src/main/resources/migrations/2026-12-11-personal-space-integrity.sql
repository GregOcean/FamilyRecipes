-- 1.1.9 个人空间数据模型收敛：私聊（personal 群）只能有自己一个人，且「私人厨房」是个人空间专用名。
-- 可重复执行。

-- 1) 私有群中除群主外的历史成员一律移出（老版本允许拉人留下的数据）
DELETE gm FROM group_member gm
  JOIN group_chat g ON g.id = gm.group_id
 WHERE g.personal = 1 AND gm.user_id <> g.manager_id;

-- 2) 私有群容量固定为 1 人，成员数按实际成员重算
UPDATE group_chat g
  SET g.max_members = 1,
      g.member_count = (SELECT COUNT(*) FROM group_member gm WHERE gm.group_id = g.id)
 WHERE g.personal = 1;

-- 3) 共享群里的厨房不允许占用「私人厨房」这个名字，
--    否则群里的每个人打开「我的」都会看到两个同名厨房（群里的 + 自己的）。
--    已有「家里的厨房」时加序号，避免再次撞名。
UPDATE kitchen k
  JOIN (
    SELECT k2.id,
           ROW_NUMBER() OVER (PARTITION BY k2.group_id ORDER BY k2.id) AS rn,
           (SELECT COUNT(*) FROM kitchen k3
             WHERE k3.group_id = k2.group_id AND k3.name = '家里的厨房') AS home_count
      FROM kitchen k2
      JOIN group_chat g2 ON g2.id = k2.group_id
     WHERE g2.personal = 0
       AND k2.name IN ('私人厨房', '个人厨房', '私人空间', '我的个人空间')
  ) t ON t.id = k.id
   SET k.name = IF(t.rn = 1 AND t.home_count = 0, '家里的厨房', CONCAT('家里的厨房 ', k.id));

-- 4) 私人空间里多余且完全空的厨房直接删掉（一个人只留一个私人厨房）；
--    有数据的重复厨房保留并已在 2026-12-11-personal-kitchen-name.sql 里加了序号。
DELETE k FROM kitchen k
  JOIN group_chat g ON g.id = k.group_id
 WHERE g.personal = 1
   AND k.name LIKE '私人厨房 %'
   AND NOT EXISTS (SELECT 1 FROM recipe r WHERE r.kitchen_id = k.id)
   AND NOT EXISTS (SELECT 1 FROM fridge_item f WHERE f.kitchen_id = k.id)
   AND NOT EXISTS (SELECT 1 FROM meal_arrangement m WHERE m.kitchen_id = k.id)
   AND NOT EXISTS (SELECT 1 FROM kitchen_staple s WHERE s.kitchen_id = k.id)
   AND NOT EXISTS (SELECT 1 FROM receipt_import i WHERE i.kitchen_id = k.id);
