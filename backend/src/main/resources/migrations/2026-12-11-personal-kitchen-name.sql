-- 个人空间默认厨房改名：个人厨房 → 私人厨房
UPDATE kitchen k JOIN group_chat g ON g.id = k.group_id
SET k.name = '私人厨房'
WHERE g.personal = 1 AND k.name IN ('个人厨房', '我的个人空间', '我的厨房');
