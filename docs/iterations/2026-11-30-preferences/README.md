# 我的偏好与分享页迭代（2026-11-30）

本轮在暖纸质视觉体系上完成 14 项改动（含追加的偏好共享、菜品反应、家庭标签与标签提醒）：

1. 底部导航进一步收紧到 50dp 左右，圆形加号从 52dp 收到 42dp，图标 19dp、文字 10sp、图标与文字间距 1dp。
2. 厨房常用品“分享到外部”改为生成 `https://familyrecipes.live/s/{token}` 免登录图文页，微信可直接打开，页面展示名称、品牌/厨房、说明和最多 6 张图。
3. 安排页支持左右滑动在“备菜 / 点菜”之间切换，顶部 Tab 同步高亮。
4. 新增“我的偏好”：喜欢/忌口、食材、自由说明、可选关联菜谱；侧栏和“我的”页均可进入；食材编辑页可直接把当前食材加入喜欢或忌口。
5. 安排页“详细编辑”按钮与下方输入框之间增加 8dp 间距；详细编辑弹窗详情区增加 6dp 间距。
6. 偏好共享：默认对相关家庭群成员可见。点击群成员头像或群设置里的成员可进入对方的只读主页；菜谱详情底部展示共同群成员的偏好备注；无关家庭不可见。
7. “我的偏好”增加收藏/踩过的菜谱区块；点击条目可打开菜谱详情。他人主页也展示同一份菜谱反应列表，只返回当前查看者可见的菜谱。
8. 家庭标签：群成员可在他人主页给成员贴多个描述标签，每个最多 10 个字或单词；标签按群独立存储、仅共同群成员可见，以暖纸色便利贴样式换行展示。
9. 自贴标签：本人也可在“我的偏好”里给自己贴标签，选择贴到自己的哪个家庭群；标签区标题改为“我的标签”。
10. 喜欢/忌口卡片操作按钮与下方分割线间距由 8dp 拉开到 24dp，避免贴线。
11. 偏好编辑弹窗底部改为“关联菜谱 / 取消 / 保存”三个按钮，保存文案不再误用“保存菜单”；不选关联菜谱直接保存即不关联。
12. 修复喜欢/忌口卡片里小型胶囊按钮底部描边被裁掉的问题：按钮所在行改为自身预留上内边距，按钮改为自绘胶囊，四边轮廓完整显示。
13. 家庭标签便利贴改为方角纸片，自绘 1.1dp 边框保证四边轮廓清晰，并在顶部钉一枚红色图钉。
14. 收到别人给自己贴的标签会默认生成“家庭标签提醒”：消息页显示入口和未读数，底部消息角标同步累加，后台同步时按系统权限发出系统通知；自己给自己贴不通知。

## 验收截图

- `home.png`：紧凑底部导航后的首页。
- `preferences.png`：我的偏好页，喜欢/忌口分区、食材条目、说明与关联菜谱。
- `plans.png`：安排页“备菜”，详细编辑与输入框之间的空隙。
- `plans-requests.png`：左滑后切到“点菜”，顶部 Tab 同步。
- `ingredient-preference.png`：食材编辑页中的“保存为偏好 / 喜欢 / 忌口”。
- `shared-profile.png`：其他成员的只读主页，只展示共同家庭群里的喜欢/忌口与关联菜谱。
- `recipe-family-notes.png`：菜谱详情底部的“家人的口味备注”，按成员展示共同群里的偏好。
- `preferences-reactions-tags.png`：我的偏好页底部的收藏/踩菜谱与收到的家庭标签便利贴。
- `shared-profile-tags.png`：他人主页的家庭标签墙，含多个不同颜色的便利贴。
- `shared-profile-tag-dialog.png`：给他人贴标签的弹窗，可选择贴到哪个共同群。
- `preferences-self-tags.png`：我的偏好底部“我的标签”与“贴个标签”入口。
- `preferences-action-spacing.png`：喜欢/忌口操作按钮与下方分割线的最终间距。
- `preferences-self-tag-dialog.png`：给自己贴标签弹窗，可选择自己的家庭群。
- `preferences-dialog-actions.png`：偏好编辑弹窗底部的“关联菜谱 / 取消 / 保存”。
- `tag-alerts.png`：消息页里的“家庭标签提醒”列表，显示谁在哪个群贴了什么标签。

截图使用 debug 包与本地 mock API 验证界面；后端真实接口与公开分享页由后端集成测试覆盖。

## 验证

- Android：`:app:compileDebugKotlin`、`:app:assembleDebug`、`:app:testDebugUnitTest` 通过。
- 后端：`backend/scripts/test-foundation.sh` 全量 155 项测试通过，含偏好共享、菜品反应、标签群隔离与自贴标签用例。
- 模拟器：`emulator-5554` 安装 debug 包，逐页截图；左右滑动切换已实测。

## 数据与接口

- 新增 `user_preference` 表，迁移 `2026-11-30-user-preferences.sql`。
- 新增 `user_tag` 表，迁移 `2026-11-30-user-tags.sql`；标签按 `group_id + target_user_id + author_id` 存储，同一人可贴多条不同标签。
- 新增 `user_tag_notification` 表，迁移 `2026-11-30-tag-notification.sql`；记录收件人、作者、标签、群与已读时间，`(recipient_id, tag_id)` 唯一。
- `kitchen_staple` 新增 `public_token`，迁移 `2026-11-30-staple-public-share.sql`。
- 偏好接口：`GET/POST /api/preferences`，`PUT/DELETE /api/preferences/{id}`。
- 偏好共享接口：`GET /api/preferences/shared/{userId}`（共同群成员可见，返回偏好、菜谱反应、标签）、`GET /api/preferences/recipe/{recipeId}`（菜谱相关群交集内的成员偏好）。
- 自有额外内容：`GET /api/preferences/extras`（本人收藏/踩菜谱、标签与可贴标签的群列表）。
- 标签接口：`POST /api/preferences/tags`（群成员可给他人或自己贴标签）、`DELETE /api/preferences/tags/{id}`（作者或标签对象可删）。
- 标签提醒接口：`GET /api/notifications/tags` 返回提醒列表与未读数；`POST /api/notifications/tags/read` 按 `throughId/fromId` 标记已读。
- 常用品公开接口：`POST /api/staples/{id}/public-share`，`GET /api/public/staples/{token}`，页面 `GET /s/{token}`。
