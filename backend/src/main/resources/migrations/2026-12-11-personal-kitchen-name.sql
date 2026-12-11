-- 个人空间统一改名：默认厨房与个人群都叫「私人厨房」
-- 1) 个人群（旧的「我的厨房群」）改名，让「消息」列表和「我的」里的厨房叫法一致
UPDATE group_chat SET name = '私人厨房'
WHERE personal = 1 AND name IN ('我的厨房群', 'My kitchen group', '个人厨房', '我的个人空间');

-- 2) 个人群下的厨房改名（历史默认名）
UPDATE kitchen k JOIN group_chat g ON g.id = k.group_id
SET k.name = '私人厨房'
WHERE g.personal = 1 AND k.name IN ('个人厨房', '我的个人空间', '我的厨房');

-- 3) 同一个个人群里如果已有多个厨房，保留最早的一个叫「私人厨房」，其余加序号，避免两个同名厨房
UPDATE kitchen k
JOIN (
    SELECT id, group_id, ROW_NUMBER() OVER (PARTITION BY group_id ORDER BY id) AS rn
    FROM kitchen
) t ON t.id = k.id
JOIN group_chat g ON g.id = k.group_id
SET k.name = CONCAT('私人厨房 ', t.rn)
WHERE g.personal = 1 AND t.rn > 1;
