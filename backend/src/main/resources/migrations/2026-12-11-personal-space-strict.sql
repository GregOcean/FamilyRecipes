-- 1.1.10 私人空间严格一对一：一个人 = 一个私人群 = 一个私人厨房。
-- 内测阶段允许硬修复：多余的私人厨房先合并数据，再删除；缺失的补齐。
-- 可重复执行。

-- 1) 把私人空间里多余厨房的数据并到主厨房（同群最小 id 的那个）
UPDATE recipe r
  JOIN kitchen k ON k.id = r.kitchen_id
  JOIN group_chat g ON g.id = k.group_id
  JOIN (SELECT group_id, MIN(id) AS primary_id FROM kitchen GROUP BY group_id) p ON p.group_id = k.group_id
   SET r.kitchen_id = p.primary_id
 WHERE g.personal = 1 AND k.id <> p.primary_id;

UPDATE fridge_item f
  JOIN kitchen k ON k.id = f.kitchen_id
  JOIN group_chat g ON g.id = k.group_id
  JOIN (SELECT group_id, MIN(id) AS primary_id FROM kitchen GROUP BY group_id) p ON p.group_id = k.group_id
   SET f.kitchen_id = p.primary_id
 WHERE g.personal = 1 AND k.id <> p.primary_id;

UPDATE meal_arrangement m
  JOIN kitchen k ON k.id = m.kitchen_id
  JOIN group_chat g ON g.id = k.group_id
  JOIN (SELECT group_id, MIN(id) AS primary_id FROM kitchen GROUP BY group_id) p ON p.group_id = k.group_id
   SET m.kitchen_id = p.primary_id
 WHERE g.personal = 1 AND k.id <> p.primary_id;

UPDATE kitchen_staple s
  JOIN kitchen k ON k.id = s.kitchen_id
  JOIN group_chat g ON g.id = k.group_id
  JOIN (SELECT group_id, MIN(id) AS primary_id FROM kitchen GROUP BY group_id) p ON p.group_id = k.group_id
   SET s.kitchen_id = p.primary_id
 WHERE g.personal = 1 AND k.id <> p.primary_id;

-- 幂等台账（user_id + request_id 主键）不迁移，直接丢弃多余厨房的记录
DELETE i FROM receipt_import i
  JOIN kitchen k ON k.id = i.kitchen_id
  JOIN group_chat g ON g.id = k.group_id
  JOIN (SELECT group_id, MIN(id) AS primary_id FROM kitchen GROUP BY group_id) p ON p.group_id = k.group_id
 WHERE g.personal = 1 AND k.id <> p.primary_id;

-- 2) 删除私人空间里多余的厨房，只保留主厨房
DELETE k FROM kitchen k
  JOIN group_chat g ON g.id = k.group_id
  JOIN (SELECT group_id, MIN(id) AS primary_id FROM kitchen GROUP BY group_id) p ON p.group_id = k.group_id
 WHERE g.personal = 1 AND k.id <> p.primary_id;

-- 3) 私人空间没有厨房的，补一个「私人厨房」
INSERT INTO kitchen (group_id, name)
SELECT g.id, '私人厨房'
  FROM group_chat g
 WHERE g.personal = 1
   AND NOT EXISTS (SELECT 1 FROM kitchen k WHERE k.group_id = g.id);

-- 4) 没有私人空间的用户补建私人群 + 群主身份 + 私人厨房
INSERT INTO group_chat (name, creator_id, manager_id, member_count, max_members, personal)
SELECT '私人厨房', u.id, u.id, 1, 1, 1
  FROM `user` u
 WHERE NOT EXISTS (
    SELECT 1 FROM group_chat g JOIN group_member gm ON gm.group_id = g.id
     WHERE gm.user_id = u.id AND g.personal = 1);

INSERT INTO group_member (group_id, user_id, role)
SELECT g.id, g.manager_id, 'manager'
  FROM group_chat g
 WHERE g.personal = 1
   AND NOT EXISTS (SELECT 1 FROM group_member gm WHERE gm.group_id = g.id);

-- 5) 每个私人群只保留群主一个成员
DELETE gm FROM group_member gm
  JOIN group_chat g ON g.id = gm.group_id
 WHERE g.personal = 1 AND gm.user_id <> g.manager_id;

UPDATE group_chat g
   SET g.max_members = 1,
       g.member_count = (SELECT COUNT(*) FROM group_member gm WHERE gm.group_id = g.id)
 WHERE g.personal = 1;

-- 6) 私人群名永远跟随厨房名（用户自己改的名字不会被覆盖）
UPDATE group_chat g
  JOIN kitchen k ON k.group_id = g.id
   SET g.name = k.name
 WHERE g.personal = 1 AND g.name <> k.name;
