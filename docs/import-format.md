# 批量导入菜谱（仅限 JSON 格式）

## 为什么只支持 JSON 导入 + 内置 AI 转换提示词

菜谱包含大量**一对多嵌套结构**：
- 多项**食材**（每项带食材名 `name`、用量 `amount`、是否主料 `is_main`）
- 多步**做法**（每步带操作描述 `description`、单步倒计时分钟数 `duration`）
- 多维**标签**（菜系 `cuisine`、口味 `taste`、品类 `dish_type`、餐次 `meal_time`、主材 `main_ingredient`、自定义 `#标签` `custom`、特殊标签 `special`）
- 多条**外部做法参考链接**（`external_recipes`：`title` + `url` + `notes`）
- 多条**非公开外部饭店 / 外卖链接**（`restaurant_links`：`title` + `url` + `notes`）

扁平表格（CSV / TSV）无法可靠表达这些嵌套层级；而用户手头的任何表格（Excel / 腾讯文档）、备忘录笔记、聊天记录，只要在 App 导入页点击 **「一键复制 AI 转换提示词」** 交给任意外部 AI，即可一次生成无损的标准 `.json` 文件导入。

---

## 接口

- `POST /api/import/upload`（multipart `file`，仅接受合法 JSON，可选 `kitchen_id`）：逐条落库，单条失败不影响其他条，单次最多 500 条。
- `GET /api/import/batches?limit=`：一级导入历史，按批次返回每次导入的基本信息（文件名、厨房、时间、成功/现存/待整理/跳过/失败统计、菜名预览）。
- `GET /api/import/batches/{batchId}?status=`：二级导入历史，返回单次导入基本信息与该次实际菜单列表。
- `DELETE /api/import/batches/{batchId}`：按批次整体删除某次导入（软删除该次导入创建的现存菜谱、撤销公开快照，并清除该批次导入记录；误删 24 小时内可在「最近删除」找回，修正文件后也可直接重新导入）。
- `GET /api/import/history?batch_id=&status=&limit=`：导入明细记录查询。
- `POST /api/import/history/{id}/reviewed`：标记某条已整理。
- `GET /api/import/template`：返回 `ai_prompt`、字段列表与完整 JSON 示例。

---

## 给 AI 的完整转换提示词（与 App 内置完全一致）

```text
请把我下面的菜谱、表格或馆子必点菜整理为合法的 JSON（保存为 .json 文件即可导入家肴 App）。
顶层固定为 {"recipes": [ ... ]}，每道菜严格使用以下字段（只有 name 必填；原文未提及的字段直接省略，不要编造）：

{
  "recipes": [
    {
      "name": "菜名（必填，1-100字）",
      "notes": "简介、心得或备注（可选）",
      "cooking_time": 20,
      "difficulty": 2,
      "servings": 3,
      "visibility": "group",
      "ingredients": [
        {"name": "食材名称", "amount": "用量（如200g/2个/少许）", "is_main": true}
      ],
      "steps": [
        {"description": "步骤具体操作说明（不要带1. 2.编号）", "duration": 5}
      ],
      "tags": {
        "cuisine": ["菜系，如：家常菜/川菜/粤菜/闽菜/湘菜/日式/意式"],
        "taste": ["口味，如：咸鲜/酸甜/麻辣/微辣/清淡/蒜香"],
        "dish_type": ["品类，如：热菜/凉菜/汤/主食/面点/甜品"],
        "meal_time": ["餐次，如：早餐/午餐/晚餐/夜宵"],
        "main_ingredient": ["主食材，如：猪肉/牛肉/鸡肉/鱼/鸡蛋/豆腐"],
        "custom": ["自定义标签，如：快手菜/下饭菜"],
        "special": ["特殊需求，如：减脂/儿童餐"]
      },
      "external_recipes": [
        {"title": "外部做法教程标题", "url": "https://...", "notes": "做法备注（可选）"}
      ],
      "restaurant_links": [
        {"title": "饭店名·菜品名", "url": "https://...", "notes": "分店或外卖点单备注（可选，App内仅好友与群成员可见）"}
      ]
    }
  ]
}

字段要求：
1. cooking_time 为总耗时整数（分钟）；steps 里的 duration 为该步骤需要倒计时的分钟数（不需要计时则省略 duration）。
2. difficulty 为 1~5 的整数（1简单、2较易、3适中、4较难、5困难）。
3. visibility 默认填 "group"（厨房/群组可见），若仅个人私密保存可填 "private"。
4. 只输出纯 JSON 内容，不要输出任何额外解释。

待整理内容如下：
```
