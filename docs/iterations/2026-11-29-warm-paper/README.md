# 暖纸质手绘厨房 UI

分支 `feature/warm-paper-ui`，从 `main` 的 `4593f72 release: 1.0.38` 创建，已合并回 `main`。本轮只改 Android 视觉层，后端、数据未动；发布版本升为 `1.0.39 (40)`，1.0.38 发布产物保持在原目录。

目标是把默认 Material 白底蓝主色，整体换到参考图的暖米纸、陶土橘、深棕细描边、圆角卡片和手绘线框风格。参考图保留在 [reference](reference/)。

## 设计系统

| Token | 日间 | 夜间 |
| --- | --- | --- |
| background | `#F7F0E1` | `#1E1915` |
| surface | `#FFFDF4` | `#2A231D` |
| primary | `#B56A45` | `#D98C62` |
| primary dark | `#87492E` | `#B56A45` |
| primary light | `#F2D7C4` | `#4A3327` |
| accent / mustard | `#D8A13E` | `#D8A13E` |
| sage | `#A8B38F` | `#7E8B6B` |
| outline | `#644C3A` | `#8A705B` |
| text primary | `#382E25` | `#F5E9D8` |
| selected surface | `#EECDB9` | `#51392B` |

- 全局字体 `sans-serif-rounded`；纸面卡片统一 20dp 圆角、1dp 深棕描边、0 阴影。
- 主按钮 24dp 胶囊、陶土底米白字；次按钮纸面底 + 陶土描边；输入框 18dp 圆角纸面底。
- 弹窗 24dp 圆角；BottomSheet 顶部圆角并加纸面背景；MaterialCardView、MaterialButton、TextInputLayout、AlertDialog 由主题默认接管。
- 新增纸感 drawable：`bg_paper_card`、`bg_paper_pill`、`bg_paper_pill_primary`、`bg_paper_pill_soft`、`bg_paper_field`、`bg_paper_nav`、`bg_paper_tag_*`、`bg_paper_avatar`、`bg_paper_icon`、`bg_paper_dialog`、`bg_paper_select`、`ic_menu_paper`、`ic_chevron_down`。
- 旧聊天、搜索、输入框、底部弹层背景全部改为纸面 + 描边，不再沿用纯白/灰底。

## 页面覆盖

- **主壳**：42dp 圆角线框菜单、纯文字厨房名、40dp 纸感搜索胶囊、圆形描边头像、陶土实心选中 Tab；底部导航改为悬浮纸卡，选中项浅陶土胶囊，加号固定 60dp 圆形陶土按钮。侧栏为 18dp 圆角纸卡列表，扫码/设置并排为两张描边卡。
- **菜谱**：两列卡片保留原逻辑，封面区、圆角、描边、字体全部进入纸感体系；筛选器为 18dp 圆角描边卡。
- **库存**：顶部 Kitchen staples 卡为浅陶土底，分类/状态筛选为纸卡；食材行改为 42dp 图标、16sp 菜名、12sp 数量、11sp 到期胶囊，按新鲜/即将到期/已过期套不同纸色标签。
- **安排**：Prep/Requests 双 Tab、编辑器、菜单卡、草稿卡自动使用纸卡与胶囊按钮。
- **消息与聊天**：消息列表、群聊输入区、发送按钮使用同一套纸面；链接卡片为白纸气泡 + 深棕描边，Kitchen staples 卡在无图片时自动收起图片区，不再出现大片空白。
- **我的/设置**：头像改为大圆角纸感框，统计卡、快捷入口、设置下拉、复选框、提醒时间全部套用 token；返回箭头统一为深色。
- **创建**：加号为 2×2 彩色纸卡四宫格；食材页输入框、下拉箭头、主按钮和底部保存按钮统一为纸感。

共处理 36 个 layout XML；主界面实际由 `MainActivity.kt` 程序化构建，`activity_main.xml` 不是运行时主壳。

## 验收

- `./gradlew :app:assembleDebug` 通过，`testDebugUnitTest` 通过。
- 已安装到 `emulator-5554`，包名 `com.familyrecipes.android.debug`。
- 逐屏截图检查：菜谱、库存、安排、菜谱详情、侧栏、消息、群聊、我的、设置、加号面板、食材编辑；另检查系统深色模式。
- 截图中修正：加号由椭圆改圆形、厨房名去掉大胶囊边框、设置下拉补手绘箭头、聊天工具条与返回箭头改为深色、Kitchen staples 消息卡去掉图片失败留下的大片空白。
- 未执行 instrumentation、真机或平板验证；登录/未登录、菜谱编辑器、群组管理、二维码、学习页等外围页面未逐屏截图。
- 深色模式已能跟随系统并保持暖棕纸感，但未逐页检查对比度。

## 截图

| 菜谱 | 库存 |
| --- | --- |
| ![菜谱](home.png) | ![库存](stock.png) |

| 安排 | 菜谱详情 |
| --- | --- |
| ![安排](plans.png) | ![详情](detail.png) |

| 侧栏 | 消息 |
| --- | --- |
| ![侧栏](drawer.png) | ![消息](messages.png) |

| 群聊 | 我的 |
| --- | --- |
| ![群聊](chat.png) | ![我的](profile.png) |

| 设置 | 加号面板 |
| --- | --- |
| ![设置](settings.png) | ![加号](add-sheet.png) |

| 食材编辑 | 深色模式 |
| --- | --- |
| ![食材](ingredient.png) | ![深色](dark.png) |
