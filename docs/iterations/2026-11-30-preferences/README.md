# 我的偏好与分享页迭代（2026-11-30）

本轮在暖纸质视觉体系上完成 6 项改动（含追加的偏好共享）：

1. 底部导航进一步收紧到 50dp 左右，圆形加号从 52dp 收到 42dp，图标 19dp、文字 10sp、图标与文字间距 1dp。
2. 厨房常用品“分享到外部”改为生成 `https://familyrecipes.live/s/{token}` 免登录图文页，微信可直接打开，页面展示名称、品牌/厨房、说明和最多 6 张图。
3. 安排页支持左右滑动在“备菜 / 点菜”之间切换，顶部 Tab 同步高亮。
4. 新增“我的偏好”：喜欢/忌口、食材、自由说明、可选关联菜谱；侧栏和“我的”页均可进入；食材编辑页可直接把当前食材加入喜欢或忌口。
5. 安排页“详细编辑”按钮与下方输入框之间增加 8dp 间距；详细编辑弹窗详情区增加 6dp 间距。
6. 偏好共享：默认对相关家庭群成员可见。点击群成员头像或群设置里的成员可进入对方的只读主页；菜谱详情底部展示共同群成员的偏好备注；无关家庭不可见。

## 验收截图

- `home.png`：紧凑底部导航后的首页。
- `preferences.png`：我的偏好页，喜欢/忌口分区、食材条目、说明与关联菜谱。
- `plans.png`：安排页“备菜”，详细编辑与输入框之间的空隙。
- `plans-requests.png`：左滑后切到“点菜”，顶部 Tab 同步。
- `ingredient-preference.png`：食材编辑页中的“保存为偏好 / 喜欢 / 忌口”。
- `shared-profile.png`：其他成员的只读主页，只展示共同家庭群里的喜欢/忌口与关联菜谱。
- `recipe-family-notes.png`：菜谱详情底部的“家人的口味备注”，按成员展示共同群里的偏好。

截图使用 debug 包与本地 mock API 验证界面；后端真实接口与公开分享页由后端集成测试覆盖。

## 验证

- Android：`:app:compileDebugKotlin`、`:app:assembleDebug`、`:app:testDebugUnitTest` 通过。
- 后端：`backend/scripts/test-foundation.sh` 全量 154 项测试通过，含新增 `PreferenceIntegrationTest` 与 `StapleIntegrationTest` 公开分享用例。
- 模拟器：`emulator-5554` 安装 debug 包，逐页截图；左右滑动切换已实测。

## 数据与接口

- 新增 `user_preference` 表，迁移 `2026-11-30-user-preferences.sql`。
- `kitchen_staple` 新增 `public_token`，迁移 `2026-11-30-staple-public-share.sql`。
- 偏好接口：`GET/POST /api/preferences`，`PUT/DELETE /api/preferences/{id}`。
- 偏好共享接口：`GET /api/preferences/shared/{userId}`（共同群成员可见）、`GET /api/preferences/recipe/{recipeId}`（菜谱相关群交集内的成员偏好）。
- 常用品公开接口：`POST /api/staples/{id}/public-share`，`GET /api/public/staples/{token}`，页面 `GET /s/{token}`。
