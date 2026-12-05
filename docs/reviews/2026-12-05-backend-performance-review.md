# Family Recipes 后端性能审查

日期：2026-12-05  
范围：`backend/`（Spring Boot 3.2 / MyBatis / MySQL），以及发布链路  
结论：当前数据量小，接口可能还“能用”，但有几处会随菜谱数、群成员数、库存条数线性恶化。最值得先处理的是 **菜谱搜索 SQL、搜索结果的 N+1、库存读接口写放大、图片鉴权与缓存、WebSocket 同步广播**。

> 2026-12-05 已按百人以内、单功能峰值 QPS < 5 的约束完成第一轮落地。改动清单、行为变化和上线 SOP 见 `2026-12-05-backend-performance-optimization.md`；本报告保留为问题清单和后续复盘点。

> 证据边界：本次以代码静态审查为主，并在本地 QA MySQL（`family_recipes_qa`，11 道菜、30 个标签、15 条库存）上跑了 `EXPLAIN`。QA 数据太小，不能代表生产耗时，但执行计划的结构问题已经能看出来。没有做生产压测，也没有修改后端代码。

---

## 0. 先看结论

| 优先级 | 问题 | 位置 | 为什么会痛 |
|---|---|---|---|
| P0 | 菜谱搜索 SQL 有 6 个无谓 `LEFT JOIN` + `DISTINCT` | `RecipeMapper.xml` 7–82、84–142 | 行膨胀后临时表 + filesort；`countSearch` 再跑一遍同样的重查询 |
| P0 | 搜索结果逐条查创建者和标签 | `RecipeService.java` 372–379 | 一页 100 条 ≈ 201 次查询 |
| P0 | 库存列表每次读取都全厨房 `UPDATE` | `FridgeService.java` 163–166、193；`FridgeItemMapper` 74–83 | 读请求变写请求，行锁竞争、undo/redo 放大 |
| P0 | 图片每次请求做 6 次 DB 查询，且 `no-store` | `MediaService.java` 48–52；`FileUploadController` 29–34 | 列表滚动重复拉原图，每次都扫引用表 |
| P0 | 群消息在请求线程里逐个 WebSocket 推送 | `ChatWebSocketHandler` 150–180 | 每个会话一次成员查询；慢客户端会拖住发送请求 |
| P1 | 群列表 3N 查询 | `GroupChatService.java` 141–153 | 消息页每次刷新都走，群多时明显 |
| P1 | `@Cacheable` 实际未生效 | `ConfigService` + `FamilyRecipesApplication` | 配置接口每次仍查 5 次库 |
| P1 | 收小票 100 项逐项插入 + 逐项全厨房重算 | `ReceiptService.java` 119–140；`FridgeService` 98 | 一个长事务、几百次查询、整厨房行锁 |
| P1 | 调度池只有 3 个线程，AI 任务在锁内跑 | `application.yml`；`TranslationService` 56；`CatalogAdminService` 166 | 慢 AI/下载会占住线程和对象锁 |
| P2 | 深分页、无界全局搜索、群解散级联删除 | `MessageService` 117–126；`SearchService`；`GroupChatService` 346–356 | 数据量大后慢查询和长事务 |

---

## 1. 索引与查询形状

### 1.1 菜谱搜索：6 个 JOIN 是纯负担

`RecipeMapper.xml` 的 `search` / `countSearch` 同时 `LEFT JOIN` 了：

- `recipe_tag`
- `recipe_ingredient`
- `ingredient`
- `user`
- `user_favorite`
- `recipe_cook`

但筛选条件里，标签、食材、收藏、做过菜都已经用 `EXISTS` 子查询完成；这些 JOIN 不参与过滤，只负责把一行菜谱扩成多行，然后靠 `DISTINCT` 收回来。`countSearch` 还要再做一次 `COUNT(DISTINCT)`。

本地 `EXPLAIN` 的直接结果：

- `recipe` 表 `type=ALL`，`Extra: Using where; Using temporary; Using filesort`
- 6 个 JOIN 全部按 `recipe.id` 回查，标签 3 行、食材 4 行地扩
- `countSearch` 同样是 `ALL` + 全部 JOIN

这意味着菜谱越多、每道菜的标签/食材/收藏越多，中间结果膨胀越厉害。`ORDER BY r.created_at DESC` 也没有对应索引，只能 filesort。

建议：

1. 删除 `recipe_tag`、`recipe_ingredient`、`ingredient`、`user_favorite`、`recipe_cook` 五个 JOIN；只保留 `user`，且仅当 `creatorUsername` 有值时才 JOIN。
2. `countSearch` 用同一套 `WHERE`，但不要 `DISTINCT`，直接 `COUNT(*)`。
3. 排序字段补索引，并限制最大页深（例如 `pageNum * pageSize <= 1000`，或改成 cursor）。
4. 如果必须保留 `creatorUsername` 模糊搜索，接受它走 `user` 表扫描，但不要让它拖累其他查询。

### 1.2 关键词 `%LIKE%` 和翻译哈希

`keyword`、`tagValue` 都是 `LIKE CONCAT('%', ?, '%')`，前置通配符让 B-Tree 索引完全失效。`tagValue` 查询还没有带 `tag_type`，现有 `idx_tag(tag_type, tag_value)` 也用不上。

翻译搜索更重：每行菜谱都要计算 `SHA2(r.name, 256)` / `SHA2(r.description, 256)`，再回查 `content_translations`。本地数据少时 `EXPLAIN` 显示 `ct` 能走 `translation_identity`，但每行两次哈希计算仍会随菜谱数线性增长；`translated_text LIKE '%...%'` 也没有索引。

建议：

- 短期：关键词搜索只搜 `name` / `description` / 标签，翻译搜索作为独立的“翻译结果”接口，或只在用户明确切换语言时执行。
- 中期：MySQL 8 加 `FULLTEXT` + `ngram` 解析器，覆盖 `recipe.name`、`recipe.description`、`recipe_tag.tag_value`；查询改用 `MATCH ... AGAINST`。
- 如果保留哈希关联：给 `recipe` 增加生成列/函数索引（`SHA2(name,256)`、`SHA2(description,256)`），避免每行现算；同时给 `content_translations.translated_text` 做全文索引。
- 标签精确搜索补 `recipe_tag(tag_value)` 索引；模糊标签搜索改全文或前缀匹配。

### 1.3 索引缺口（按查询补，不要一次全加）

QA 库确认的现状：

- `recipe` 只有 `idx_creator`、`idx_name`、`idx_recently_cooked`、`fk_recipe_kitchen`
- 没有 `deleted_at`、`visibility`、`created_at`、`owner_group_id`、`cover_image` 索引
- `meal_arrangement` 只有 `(owner_id, updated_at)`，没有 `kitchen_id`
- `recipe_tag` 只有 `(recipe_id)`、`(tag_type, tag_value)`
- `recipe_image.url`、`cooking_step.image`、`external_recipe.thumbnail`、`fridge_item.image_url` 都没有索引
- `fridge_item` 有 `(kitchen_id, status, expiry_date)`，这一条是好的

候选 SQL（先在 QA 上逐条 `EXPLAIN`，不要直接在生产一次性执行）：

```sql
-- 菜谱列表：公开/个人/厨房
ALTER TABLE recipe
  ADD INDEX idx_recipe_feed (deleted_at, visibility, created_at, id),
  ADD INDEX idx_recipe_creator_feed (creator_id, deleted_at, created_at, id),
  ADD INDEX idx_recipe_kitchen_feed (kitchen_id, deleted_at, created_at, id),
  ADD INDEX idx_recipe_owner_group (owner_group_id, deleted_at),
  ADD INDEX idx_recipe_cover (cover_image(191));

-- 备菜/点菜列表按厨房过滤
ALTER TABLE meal_arrangement
  ADD INDEX idx_meal_kitchen (kitchen_id, updated_at, id);

-- 标签精确/前缀搜索
ALTER TABLE recipe_tag
  ADD INDEX idx_tag_value (tag_value);

-- 图片引用反查
ALTER TABLE recipe_image   ADD INDEX idx_image_url (url(191));
ALTER TABLE cooking_step   ADD INDEX idx_step_image (image(191));
ALTER TABLE external_recipe ADD INDEX idx_external_thumb (thumbnail(191));
ALTER TABLE fridge_item    ADD INDEX idx_fridge_image (image_url(191));
```

注意：

- `recipe_feed` 里的 `visibility` 是低基数列，单独看价值不大，主要是配合 `deleted_at + created_at` 做覆盖排序；是否命中要用真实数据验证。
- `owner_group_id` 只对“群组可见”有效；`shared_group_ids` 是 JSON，仍然要靠 `JSON_CONTAINS`，索引帮不上。要彻底解决，需要把共享群组拆成 `recipe_shared_group(recipe_id, group_id)` 关联表。
- 前缀索引长度要结合实际 URL 长度；`recipe.cover_image` 是 `VARCHAR(255)`，191 前缀通常够等值查找，但要做覆盖索引就不够。

### 1.4 无界全局搜索

`SearchService.globalSearch` 先 `searchByKeyword` / `searchIngredients` 把**所有匹配行**加载到 Java，再在内存里分页。`RecipeMapper.searchByKeyword` 和 `IngredientMapper.searchIngredients` 都没有 `LIMIT`。

菜谱从几十道涨到几千道后，一次搜索可能把几千条实体全部查出来。建议：

- SQL 层直接分页，至少 `LIMIT 200` 作为候选上限；返回 `total` 用独立 `COUNT`。
- 食材目录本身有限，可以整体缓存；菜谱搜索不要全量加载。
- `SearchService` 的内存排序只能在候选集很小的时候用。

### 1.5 深分页

`MessageService.getMessages` 仍然接受 `pageNum` 到 100 万，SQL 用 `LIMIT offset, size`；`RecipeService.searchRecipes` 也允许 `pageNum` 到 100 万。深页会扫描并丢弃大量行。

项目里已经有 `history(groupId, beforeId, limit)` 游标接口，移动端应优先用它；服务端可以把 `pageNum` 上限收紧，或规定 `offset > 1000` 直接拒绝。

---

## 2. 缓存

### 2.1 `@Cacheable` 目前是空转

`ConfigService` 的 5 个方法都标了 `@Cacheable`，但：

- `FamilyRecipesApplication` 没有 `@EnableCaching`
- `pom.xml` 没有 cache starter / Caffeine / Redis

所以这些注解没有代理拦截，`/api/config/all` 每次仍然查 5 次库。

建议最小改动：

```java
@SpringBootApplication
@EnableCaching
public class FamilyRecipesApplication { ... }

@Bean
CacheManager cacheManager() {
    return new ConcurrentMapCacheManager("config");
}
```

配置数据是只读的（改配置需要重启/迁移），用 `ConcurrentMapCacheManager` 就够，不必引入 Redis。上线后 `/api/config/all` 从 5 次查询降到 0 次（进程内）。

### 2.2 食材目录 / 分类

`IngredientResolutionService.suggest()` 每次遇到未匹配食材都 `ingredients.findAll()`，把整个食材表拉进内存再过滤。收小票 100 项、多项未匹配时，这会变成 100 次全表加载。

建议：

- 食材目录（`is_catalog=1`）用本地缓存，启动预热，写操作时失效；
- `suggest` 在缓存列表上做模糊匹配；
- 或者把匹配下推到 SQL，用 `name LIKE` + `LIMIT 5`，不要全量加载。

### 2.3 图片 HTTP 缓存

`FileUploadController.image()` 明确返回 `Cache-Control: no-store`。图片文件名是 UUID、内容不可变，非常适合长缓存。

建议：

- 登录态图片：`Cache-Control: private, max-age=86400, immutable`（先 1 天，兼顾撤权）；
- 公开分享图片：`public, max-age=31536000, immutable`；
- 加 `ETag`（文件名本身就可以作为强 ETag）和 `Last-Modified`；
- 不要对不可变图片用 `no-store`。

### 2.4 不要乱缓存的东西

- 带 `viewerId` 的搜索/可见性结果不要做全局缓存；如果要做，key 必须包含用户，且 TTL 很短。
- 菜谱 `view_count` 这类高频写不要靠缓存“遮住”，先解决写放大。

---

## 3. 图片存储与加载

### 3.1 每个图片请求 6 次 DB 查询

`MediaService.read()`：

1. `ownerIncludingDeleted(filename)`：1 次
2. `visibleReferences(url, viewerId)`：1 次（内部还有 4 个 `OR EXISTS` + 可见性 `EXISTS`）
3. `fridgeReferences`：1 次
4. `stickerReferences`：1 次
5. `avatarReferences`：1 次
6. `stapleReferences`：1 次

本地 `EXPLAIN` 显示 `visibleReferences` 的主表 `recipe` 是 `ALL`，并且对每道菜还要做 `meal_arrangement` 的 `ALL` 扫描（`JSON_CONTAINS`）。`recipe.cover_image` 等 URL 列没有索引，数据量上来后，每张图片都会扫一遍菜谱表。

建议：

- 把 5 个引用检查合并成一个 `EXISTS ... UNION ALL ... LIMIT 1` 查询，命中即返回，不要做 5 次 `COUNT(*)`。
- 给 URL 列加前缀索引（见 1.3）。
- 对“自己的图片”直接走 owner 判断，跳过引用检查（现在已经是这样，保持）。
- 对公开分享图片，用 token + 文件名直接放行，不要查引用表。
- 如果仍觉得重，给 `media_file` 加一个 `visibility`/`reference_count` 冗余字段，写内容时维护，读时只查一行；这比每次反查 11 张表更稳。

### 3.2 上传一律转 PNG，没有缩略图

`MediaService.upload()` 用 `ImageIO.write(..., "png", ...)`，不管原图是 JPEG 还是 PNG，都转成无损 PNG。手机拍的照片转 PNG 后往往比 JPEG 大几倍，10MB 上限、2000 万像素，存储和带宽都会吃亏。

建议：

- 保留原图，同时生成 320px / 800px 两档 WebP（或 AVIF）缩略图；
- 列表/卡片用小图，详情页再按需加载大图；
- 上传时做 EXIF 旋转、尺寸限制和压缩质量选择；
- 如果短期不做多规格，至少不要把所有 JPEG 转成 PNG，可以保留 JPEG 原格式。

### 3.3 图片仍然经过 Tomcat

目前没有看到 Nginx 直接 alias `/api/upload/files/`，图片请求会进 Spring，再做鉴权和引用检查。对个人/家庭规模够用；如果以后有公开分享页流量，建议：

- 公开图片走 Nginx `alias` + 长缓存，或对象存储/CDN；
- 登录图片用短时签名 URL，避免每次回源应用；
- 不要把原图直接塞进列表接口的 JSON。

---

## 4. 循环查库 / N+1

| 位置 | 每次请求的查询量 | 说明 |
|---|---|---|
| `RecipeService.searchRecipes` 372–379 | `2 + 2N` | 每条结果查 creator + tags；N=100 时约 201 次 |
| `GroupChatService.getUserGroups` 141–153 | `1 + 3N` | 每个群查最后消息、未读数、已读位置 |
| `ChatWebSocketHandler.broadcastToGroup` 166–175 | `1 + N` | 每个在线会话查一次 `isGroupMember` |
| `PreferenceService.sharedProfile` 119–124 | `1 + N` | 每条菜谱偏好都 `relatedRecipeGroups()`，内部再查 recipe + kitchen |
| `ReceiptService.save` 133–139 | 约 `100 × (3–5 + 2)` | 每项独立 resolve + addItem + 全厨房 expiry 重算 |
| `IngredientResolutionService.suggest` 80–85 | 每次未匹配 1 次全表 | `findAll()` 加载整个食材表 |
| `FridgeItemMapper.findByKitchenId` | `1 + 2N` | 每行两个相关子查询取分类名、owner 名 |
| `CatalogAdminService.create` | 每个 id 查 recipe/images/tags/translation | 管理员低并发路径，优先级低 |

### 4.1 菜谱搜索 N+1

```java
for (Recipe recipe : recipes) {
    recipe.setCreator(userMapper.findById(recipe.getCreatorId()));
    recipe.setTags(recipeTagMapper.findByRecipeId(recipe.getId()));
}
```

建议加两个批量方法：

- `UserMapper.findByIds(Collection<Long>)`，一次 `IN` 查完；
- `RecipeTagMapper.findByRecipeIds(Collection<Long>)`，一次查完按 `recipe_id` 分组。

如果 `creatorId` 为 null（公共种子菜谱），直接跳过，不要发 `findById(null)`。

### 4.2 群列表 3N

`getUserGroups` 对每个群分别查：

- `getLastMessage(groupId)`
- `getUnreadCount(userId, groupId)`
- `getReadPosition(userId, groupId)`

建议改成一条聚合 SQL，或至少三次批量查询：

- 最后消息：`GROUP BY group_id` 取 `MAX(id)` 再 join；
- 未读数：按 `group_id` 聚合 `COUNT`；
- 已读位置：一次 `WHERE user_id=? AND group_id IN (...)`。

群数量在家庭场景不大，但消息页每次刷新都走，属于“低数据也容易感觉到”的路径。

### 4.3 WebSocket 广播 N+1 + 同步写

`broadcastToGroup` 对每个会话：

- `jwt.validateToken`（CPU）
- `groups.isGroupMember`（1 次 DB）
- `synchronized(session) { session.sendMessage(...) }`（同步网络写）

这是在 `AFTER_COMMIT` 事件里执行的，也就是**发送消息的请求线程**在提交后还要逐个推送。一个慢客户端、或一个网络抖动，就会拖住发送者的响应。

建议：

- 订阅时已经校验过成员身份，广播时不必每个消息都查一次；成员被移除时主动踢掉会话。
- 用 `ConcurrentWebSocketSessionDecorator` 设置发送缓冲上限和超时。
- 把广播丢到独立的有界线程池，不要占用请求线程。
- 序列化一次，复用字符串（现在已经是这样）。

### 4.4 偏好共享页

`sharedProfile` 遍历用户的所有偏好，对每条带 `recipeId` 的偏好调用 `relatedRecipeGroups`：

- 查 `recipe`
- 可能查 `kitchen`
- 解析 `shared_group_ids`

偏好条目多时是典型 N+1。建议先一次性查出所有相关 recipe + kitchen group，再在内存里做交集。

### 4.5 收小票导入

`ReceiptService.save` 已经是 `@Transactional`，里面逐项：

- `resolution.resolve(...)`：匹配食材，未匹配时可能 `findAll()`
- `fridge.addItem(item)`：插入后再 `updateExpiryStatus(kitchenId)`，把整个厨房的库存状态重算一遍
- `addItem` 结束还 `findById` 一次

100 项就是 100 次全厨房 `UPDATE` + 几百次查询，事务和行锁都会很长。建议：

- 批量解析/匹配食材，一次 `IN` 查候选；
- 批量 `INSERT` 库存；
- 整个导入只调用一次 `updateExpiryStatus`，或改为只更新受影响的几行；
- 不要在循环里逐项 `findById`，需要返回时批量查。

---

## 5. 队列与阻塞

### 5.1 调度池只有 3 个线程

`application.yml`：

```yaml
spring:
  task:
    scheduling:
      pool:
        size: 3
```

同时有：

- `TranslationService.work()`：每 2 秒，AI 超时 120 秒
- `RecipeEnrichmentService.processOne()`：每 10 秒，AI 超时 120 秒
- `TranslationBackfill.scan()`：每 30 秒
- `CatalogAdminService.tick()`：每 3 秒
- `MediaService.cleanTrash()`：每小时

只要有 3 个慢任务同时占住线程，`CatalogAdminService.tick()` 和媒体清理就会排队。建议：

- 把 AI 任务和轻量定时任务拆到不同 `TaskScheduler`；
- 或把 `pool.size` 提到 6–8，并给 AI 调用设置明确的连接/读取超时；
- 给队列加指标：pending 数、最老任务年龄、连续失败次数。

### 5.2 `synchronized` 里做网络 IO

- `TranslationService.work()` 是 `synchronized`，内部调用 `client.complete(...)`，最长 120 秒。
- `RecipeEnrichmentService.processOne()` 是 `synchronized`，内部 AI 调用。
- `CatalogAdminService.apply()` 是 `synchronized`，内部 `downloadImage()` 最长 10 秒连接 + 20 秒读取，还可能是 10MB。
- `CatalogAdminService.tick()` 也是 `synchronized`，会被 `apply` 阻塞。

单机个人应用这样写能跑，但一旦 AI 慢、图片下载慢，管理端和定时任务会互相等。建议：

- 把网络请求移到锁外：先在锁内取任务/状态，释放锁，再执行 AI/下载，最后用短事务写回。
- `apply` 的下载和 `media.upload` 放到锁外，只对 DB 更新加锁。
- 如果未来多实例，`synchronized` 不够，需要 DB 行锁/租约（`SELECT ... FOR UPDATE SKIP LOCKED` 或任务表租约）。

### 5.3 翻译回填的查询风暴

`TranslationBackfill.scan()` 每 30 秒遍历 11 张表，每张表取 20 行，每行每个字段调用一次 `lookup`。最坏一轮约 `11 × 20 × 2 = 440` 次 `lookup`，每次至少一条 `SELECT`，还可能 `INSERT IGNORE`。

翻译开启时，这相当于每 30 秒一次小型查询风暴。建议：

- 只扫描有更新的行（`updated_at > cursor`），不要无条件轮询；
- 或改成按需入队 + 低频补偿；
- 批量查询 `content_translations` 判断是否已存在，不要逐条 `lookup`。

### 5.4 连接池没有显式配置

`application.yml` 没有 Hikari 配置，Spring Boot 默认 `maximum-pool-size=10`。Tomcat 默认 200 个请求线程，突发时会出现“请求线程等连接”，看起来像接口慢，实际是池不够或长事务占连接。

建议显式配置并从监控验证：

```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 20
      minimum-idle: 5
      connection-timeout: 3000
      validation-timeout: 1000
      leak-detection-threshold: 20000
```

同时开 MySQL 慢查询日志（`long_query_time=0.2`），先抓真实慢 SQL，再决定加不加索引。

---

## 6. 锁范围与死锁

### 6.1 每条群消息都锁群行

`MessageService.sendMessage` 第 44 行：

```java
if (groupChatMapper.lockById(groupId) == null) ...
```

`lockById` 是 `SELECT * FROM group_chat WHERE id=? FOR UPDATE`。每个发送消息的请求都会锁住群行，直到事务结束。同一个群的消息因此串行化；高频群聊会明显受限。

如果只是为了确认群存在，改成普通 `findById` 即可；如果是为了防止“发送中被解散”，可以：

- 用 `group_chat.deleted_at` 软删除 + 普通读；
- 或只在解散/成员变更时锁群，发送消息不锁。

### 6.2 解散群是级联大事务

`dismissGroup` 第 346–356 行锁群后直接 `deleteGroup`。按注释，成员、消息、厨房都会级联删除。群消息多时，这是一个长事务和大量行锁，回滚成本也高。

建议：

- 软删除群（`deleted_at`），异步清理消息/成员；
- 或分批删除，避免一次事务删几万条消息；
- 删除顺序保持固定（群 → 成员 → 消息 → 厨房），降低死锁概率。

### 6.3 收藏/差评锁菜谱行

`toggleFavorite` / `toggleDislike` 先 `lockById(recipeId)`，再改计数。单菜谱维度可接受，但热门菜谱的并发收藏会串行。

可以改成：

- 唯一键 `(user_id, recipe_id)` 保证幂等；
- `UPDATE recipe SET favorite_count = favorite_count + 1 WHERE id=?` 原子增减；
- 不再需要 `FOR UPDATE`，除非要读旧值做通知。

### 6.4 常用品入库锁用户行

`StapleService.stock` 第 56 行：

```java
db.queryForObject("SELECT id FROM user WHERE id=? FOR UPDATE", Long.class, user);
```

它把同一个用户的所有入库操作串行化。这个锁主要是为了配合 `client_mutation_id` 做幂等；可以改为：

- 唯一键 `(user_id, client_mutation_id)` + `INSERT ... ON DUPLICATE KEY`；
- 先查 mutation，再决定插入，不加用户行锁。

### 6.5 收小票的长事务

`ReceiptService.save` 锁 `receipt_import` 行后，循环 100 项，每项调用 `addItem`，每项又全厨房 `UPDATE`。这个事务会持有：

- `receipt_import` 行锁
- 100 条 `fridge_item` 插入锁
- 全厨房 `fridge_item` 更新锁

建议拆成“小事务批量插入 + 一次状态重算”，或把状态重算改成异步。

### 6.6 媒体清理的锁顺序

`MediaService.cleanTrash` 对每个文件：

1. `mapper.lock(name)` 锁 `media_file`
2. `mapper.references(url)` 反查 11 张表
3. `trashFile` / `purged`

如果内容写入事务先锁内容行、再更新 `media_file`，而清理先锁 `media_file`、再查内容，理论上存在交叉等待。当前内容写入基本是先校验媒体再写内容，风险不高，但建议：

- 统一“先内容、后媒体”的锁顺序；
- 每批 500 个文件逐个短事务已经是好做法，继续保持；
- 给 `references` 加超时/慢日志，避免单个文件反查拖住整批。

### 6.7 做得好的地方

- `FriendshipService` 对两个用户按 id 排序后加锁，避免经典 ABBA 死锁。
- 群成员变更、发消息都先锁群行，顺序一致。
- 收藏/差评按单菜谱加锁，粒度不算大。

---

## 7. 建议修复顺序

### P0（先做，收益最大）

1. **重写菜谱搜索 SQL**：去掉 5 个无谓 JOIN；`countSearch` 不再 `DISTINCT`；补 `deleted_at/created_at` 等索引；用真实数据 `EXPLAIN` 验证。
2. **批量加载搜索结果**：creator + tags 两次批量查询，消除 2N。
3. **库存读接口去掉写操作**：`getUserFridgeItems` 不再 `updateExpiryStatus`；状态重算放到写入后或每日定时任务。
4. **图片链路**：`no-store` 改长缓存；5 个引用 `COUNT` 合并成一次 `EXISTS`；补 URL 索引。
5. **WebSocket 广播异步化**：不要在每个消息上查成员；用有界线程池 + 发送超时。

### P1（一两次迭代内）

6. 群列表 3N 改批量聚合。
7. 开启 `@EnableCaching` + 本地 `CacheManager`。
8. 收小票导入批量化，去掉逐项全厨房重算。
9. `IngredientResolutionService.suggest` 用缓存/ SQL 匹配，去掉 `findAll()`。
10. Hikari 参数 + 慢查询日志 + 队列指标。

### P2（数据量上来前）

11. 全文索引/独立搜索服务，替代 `%LIKE%` + SHA2。
12. 群解散软删除 + 异步清理。
13. 消息/菜谱深分页改 cursor，收紧 `pageNum` 上限。
14. 图片多规格 + WebP/AVIF + Nginx/CDN。

---

## 8. 部署脚本

新增：`deploy-current.command`

默认行为是“用当前源码重新打包当前版本，然后部署”。如果同版本发布包已存在，会先归档到 `familyrecipes-release/archive/`，避免 `prepare-release.sh` 拒绝覆盖。

```bash
bash deploy-current.command --dry-run     # 只检查并打印计划，不构建、不部署
bash deploy-current.command               # 重新打包 + 部署（会提示 REBUILD / DEPLOY）
bash deploy-current.command --existing    # 只部署已有发布包
bash deploy-current.command --build-only  # 只打包
```

脚本本身不做任何自动部署；必须输入 `REBUILD`（同版本重打）和 `DEPLOY`（真正上传）才会继续。

当前仓库状态：

- `versionName 1.0.54`、`versionCode 55`
- 最新提交 `ccd88b8`
- `familyrecipes-release/1.0.54` 已存在，且 `--dry-run` 检测到源码比发布包新

因此：

- 如果只是想把当前 UI 改动发给自己测试，可以 `--dry-run` 确认后运行默认模式，输入 `REBUILD`。但 versionCode 仍是 55，Android 不会把它当成升级，只能覆盖安装。
- 如果要正式发版，建议先把 `versionCode` 增到 56、`versionName` 改成 `1.0.55`，再运行脚本；这样 APK 才会被识别为新版本。

部署仍沿用现有链路：

- `scripts/prepare-release.sh`：构建 backend JAR + release APK + 迁移 SQL
- `scripts/publish-release.sh`：上传到 `root@152.42.242.92:/root/familyrecipes-release/<version>`
- 服务端 `deploy-current-server.sh`：备份数据库/JAR/APK/Nginx，执行迁移，重启 `familyrecipes`，健康检查，失败回滚

---

## 9. 下一步建议

如果只做一件事：先改 `RecipeMapper.xml` 的搜索 SQL 和 `RecipeService` 的 2N 加载，这两处是“数据量一涨就最先坏”的地方。

如果要做完整一轮：按 P0 顺序改完后，在 QA 库造 1 万道菜、200 个群、1 万条消息、5000 条库存，跑一次 `EXPLAIN ANALYZE` + 简单压测，再决定索引和连接池参数。当前 QA 数据只有 11 道菜，无法证明索引一定被使用。
