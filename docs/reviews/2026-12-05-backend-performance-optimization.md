# 后端性能优化落地说明（2026-12-05）

## 结论

本次按“用户 < 100、单功能峰值 QPS < 5、单实例部署”的前提，优先消除读放大、N+1、无索引扫描和请求线程阻塞；不引入 Redis、消息队列或全文索引等新基础设施。功能语义保持不变，只有两处可感知的行为差异，见下文“行为变化”。

## 已落地改动

| 区域 | 改动 | 效果 |
| --- | --- | --- |
| 菜谱搜索 | `RecipeMapper.xml` 的 `search` / `countSearch` 删除 5 个只造成行膨胀的 `LEFT JOIN`，去掉 `DISTINCT`；仅当按创建者用户名筛选时才 join `user` | 搜索主表从全表 + 临时表/去重，变为单表索引扫描；`countSearch` 不再 `COUNT(DISTINCT)` |
| 菜谱列表 N+1 | 新增 `UserMapper.findByIds`、`RecipeTagMapper.findByRecipeIds`，`RecipeService.searchRecipes` 批量回填创建者和标签 | 一页 100 条从约 201 次查询降到约 3 次 |
| 群列表 N+1 | 新增 `MessageMapper.findLastMessages`、`findUnreadCounts`、`findReadPositions`，`GroupChatService.getUserGroups` 批量填充 | 群列表从 `1+3N` 降到约 4 次查询 |
| 库存读放大 | `FridgeService.getUserFridgeItems` 不再每次读库存都 `UPDATE` 全厨房；新增每 10 分钟一次的全量状态刷新；小票导入 100 项只在循环结束后刷新一次 | 读接口不再产生写放大和行锁 |
| 图片访问 | `MediaService.read` 用单条 `visibleReferenceExists` 替代 5 次 `COUNT`；`media_file.owner*` 去掉 `FOR UPDATE`；登录图片改为 `private, max-age=3600`，公开图片改为 `public, max-age=31536000, immutable` | 每次读图从 6 次 DB 查询降到 2 次；浏览器/CDN 可缓存，同时保留权限变更后的较短失效窗口 |
| 缓存 | 启用 `@EnableCaching`，增加进程内 `ConcurrentMapCacheManager`；`ConfigService` 原有注解生效；食材目录增加 `IngredientCatalogCache`，新增食材时失效 | 配置和食材建议不再反复全表读 |
| WebSocket | 广播改为有界线程池异步执行；广播前一次查询群成员 ID，不再每个会话查一次 `isGroupMember` | 发送请求不再被慢客户端拖住；每消息从 N 次成员查询降到 1 次 |
| 连接池/调度 | Hikari 最大 20、最小 5、连接超时 3 秒、泄漏检测 20 秒；调度线程从 3 提到 5 | 避免默认 10 连接和 3 线程在 AI 长任务时被占满 |
| 全局搜索 | 全局搜索 SQL 增加候选上限：菜谱 500、食材 200 | 避免关键词搜索先全量加载再内存分页 |
| 索引 | 新增幂等迁移 `2026-12-05-performance-indexes.sql`，覆盖菜谱 feed/群组/创建者/厨房、备菜厨房、图片 URL 等 | 已加入 `prepare-release.sh` 和 `deploy-current-server.sh` 的迁移列表 |

## 行为变化

1. **库存过期状态最多延迟约 10 分钟。** 读库存不再即时重算状态；新增、编辑、消耗恢复、批量导入仍会立即刷新对应厨房。定时任务启动后 1 分钟首跑，之后每 10 分钟一次。
2. **WebSocket 广播是有界队列。** 队列满时会丢弃本次实时推送，但消息已经落库，客户端重新拉取即可；不会丢消息数据。
3. **全局搜索最多返回 500 条菜谱 / 200 条食材候选。** 超过上限时 `total` 是候选数而不是全库精确总数；当前 UI 分页远小于该上限。

## 验证结果

- `mvn test`：156 个测试，0 失败；其中 93 个需要独立 MySQL 的集成测试按设计跳过。
- 在 QA 库执行全部集成测试：93 个测试，0 失败（`FoundationIntegrationTest` 74 个，包含图片可见性、库存、群列表批量查询）。
- 索引迁移在 QA 连续执行两次成功，第二次全部走幂等分支。
- QA `EXPLAIN`：菜谱搜索主表已使用 `idx_recipe_feed`，不再出现 `Using temporary`；`countSearch` 不再临时表去重。
- 用新 JAR 在 `8081` 启动 QA 后端，`/api/config/catalog-summary` 返回 `code=200`，`/api/recipes/search` 正常返回并带出批量标签。

## 上线 SOP

> 用户偏好：不自动部署。以下命令仅在明确要求上线时执行。

### 0. 提交与检查

```bash
cd /Users/wangyang/Documents/personal_projects/FamilyRecipes
git status
git diff --stat
```

### 1. 本地构建与测试

```bash
cd backend
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
"/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn" -B -ntp test
"/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn" -B -ntp -DskipTests package
```

需要跑完整集成测试时：

```bash
cd /Users/wangyang/Documents/personal_projects/FamilyRecipes
bash backend/scripts/test-foundation.sh
```

### 2. QA 库执行迁移并冒烟

```bash
cd /Users/wangyang/Documents/personal_projects/FamilyRecipes
set -a; source backend/.env; set +a
DOCKER=/Applications/Docker.app/Contents/Resources/bin/docker

$DOCKER exec -i familyrecipes-dev-mysql-1 \
  mysql -uroot -p"$LOCAL_DB_ROOT_PASSWORD" family_recipes_qa \
  < backend/src/main/resources/migrations/2026-12-05-performance-indexes.sql

# 再执行一次，确认幂等
$DOCKER exec -i familyrecipes-dev-mysql-1 \
  mysql -uroot -p"$LOCAL_DB_ROOT_PASSWORD" family_recipes_qa \
  < backend/src/main/resources/migrations/2026-12-05-performance-indexes.sql
```

启动 QA 后端并检查：

```bash
cd backend
set -a; source .env; set +a
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export DB_URL='jdbc:mysql://127.0.0.1:3308/family_recipes_qa?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&allowPublicKeyRetrieval=true&useSSL=false'
"$JAVA_HOME/bin/java" -jar target/backend-1.0.0.jar --server.port=8081

# 另开终端
curl -sf http://127.0.0.1:8081/api/config/catalog-summary
curl -sf 'http://127.0.0.1:8081/api/recipes/search?pageNum=1&pageSize=5'
```

### 3. 生产发布

先说明执行位置：`deploy-current.command` 和 `prepare-release.sh` 都在本机 Mac 上执行，负责编译后端、构建签名 APK、生成发布包；`publish-release.sh` 再通过 SSH 把发布包上传到 `root@152.42.242.92`，由服务器上的 `deploy-current-server.sh` 执行备份、迁移、重启和健康检查。不是直接在服务器上跑前两条命令。

当前版本仍是 `1.0.54 / versionCode 55`。如果这次要作为正式 App 版本发布，先递增 `android/app/build.gradle` 的 `versionCode` 和 `versionName`；只更新后端则可以继续用当前版本。

```bash
cd /Users/wangyang/Documents/personal_projects/FamilyRecipes

# 只检查，不构建、不上传
bash deploy-current.command --dry-run

# 只构建发布包，不部署；--yes 只跳过“重打同版本”的确认
bash deploy-current.command --build-only --yes

# 明确要上线时再执行：直接部署刚构建好的发布包
bash deploy-current.command --existing
# 看到提示后输入 DEPLOY
```

如果本地还没有发布包，或者改完代码想“重新构建并一次性部署”，用下面的命令，按提示输入 `REBUILD` 和 `DEPLOY`：

```bash
bash deploy-current.command
```

`deploy-current.command` 会调用 `prepare-release.sh` 复制新迁移，再由服务器端 `deploy-current-server.sh` 备份数据库/JAR/APK/Nginx、执行迁移、重启并做健康检查；失败会自动回滚。SSH 提示 password 时输入服务器 root 密码。

> 注意：`--yes` 会跳过所有人工确认，只适合已经明确知道当前版本和发布内容时使用；首次上线不要直接加。

### 3.1 本地构建常见失败

| 现象 | 原因 | 处理 |
|---|---|---|
| `PKIX path building failed`，卡在下载 `gradle-8.2-bin.zip` | 旧版脚本把 `GRADLE_USER_HOME` 指到全新的 `/private/tmp/fr-gradle-cache`，Java 17 重新下载 Gradle 时证书链校验失败 | 已改为复用 `~/.gradle`；确认本机已有 Gradle 8.2 缓存 |
| `缺少 Maven` | 非交互 shell 的 `PATH` 里没有 `mvn`，也没检测到 Docker CLI 的完整路径 | 已自动探测 `/Applications/Docker.app/Contents/Resources/bin/docker` 和 IntelliJ 自带 Maven；也可以显式 `MAVEN_BIN=/path/to/mvn bash deploy-current.command ...` |
| 构建失败后看到“已恢复旧发布包” | 这是脚本的保护逻辑，失败发生在本地，线上没有被修改 | 修好本地构建后重新 `--build-only --yes`，再 `--existing` 部署 |

发布前确认发布包完整：

```bash
cd familyrecipes-release/1.0.54
shasum -a 256 -c SHA256SUMS
```

### 4. 上线后验证

```bash
curl -sf https://familyrecipes.live/api/config/catalog-summary
curl -sf 'https://familyrecipes.live/api/recipes/search?pageNum=1&pageSize=5' | head -c 500
ssh root@152.42.242.92 'systemctl status familyrecipes --no-pager | head -20'
ssh root@152.42.242.92 'journalctl -u familyrecipes -n 100 --no-pager'
```

数据库侧确认索引已存在：

```bash
ssh root@152.42.242.92 "mysql family_recipes -e \"SHOW INDEX FROM recipe WHERE Key_name LIKE 'idx_recipe_%';\""
```

### 5. 回滚

索引是纯新增、向后兼容，不需要为了回滚删除。应用回滚只需重新部署上一个发布包：

```bash
cd /Users/wangyang/Documents/personal_projects/FamilyRecipes
bash scripts/publish-release.sh <上一个版本号>
```

如果确认要撤销本次索引（一般不需要）：

```sql
ALTER TABLE recipe DROP INDEX idx_recipe_feed;
ALTER TABLE recipe DROP INDEX idx_recipe_owner_group;
ALTER TABLE recipe DROP INDEX idx_recipe_creator_deleted;
ALTER TABLE recipe DROP INDEX idx_recipe_kitchen_deleted;
ALTER TABLE meal_arrangement DROP INDEX idx_meal_kitchen_updated;
ALTER TABLE recipe_image DROP INDEX idx_recipe_image_url;
ALTER TABLE cooking_step DROP INDEX idx_cooking_step_image;
ALTER TABLE external_recipe DROP INDEX idx_external_recipe_thumbnail;
ALTER TABLE fridge_item DROP INDEX idx_fridge_item_image;
```

## 后续观察

- 单实例进程内缓存不支持多实例；扩容到多台时必须换 Redis 或带失效广播的缓存。
- 如果菜谱量继续增长，下一步再评估 `FULLTEXT ngram` 或独立搜索服务；当前 `%LIKE%` + 候选上限在百人规模足够。
- 图片多规格/WebP/AVIF 会牵动 Android 取图链路，本次只做了引用检查和 HTTP 缓存，未改图片格式。
- 关注 Hikari `active`、`pending`、请求 P95、WebSocket 广播队列丢弃日志；如果出现持续排队，再考虑升连接池或拆分 AI 任务队列。
