package com.familyrecipes.controller;

/** 批量导入 JSON 示例与 AI 整理提示词，给用户和外部 AI 直接使用。 */
final class ImportTemplates {
    private ImportTemplates() { }

    static final String EXAMPLE_JSON = """
        {
          "recipes": [
            {
              "name": "炝肉汤",
              "notes": "外婆的拿手汤，肉片滑嫩，汤头清甜",
              "cooking_time": 20,
              "difficulty": 2,
              "servings": 3,
              "visibility": "group",
              "ingredients": [
                {"name": "猪里脊肉", "amount": "200g", "is_main": true},
                {"name": "地瓜粉", "amount": "3勺", "is_main": false},
                {"name": "花菜", "amount": "半颗", "is_main": false},
                {"name": "盐", "amount": "少许", "is_main": false}
              ],
              "steps": [
                {"description": "里脊肉逆纹切薄片，加少许盐抓匀后裹满地瓜粉"},
                {"description": "水烧开先下花菜煮软，转小火逐片下肉片定型", "duration": 5},
                {"description": "汤再次沸腾后调味，撒葱花出锅", "duration": 2}
              ],
              "tags": {
                "cuisine": ["闽菜", "家常菜"],
                "taste": ["咸鲜", "清淡"],
                "dish_type": ["汤"],
                "meal_time": ["午餐", "晚餐"],
                "main_ingredient": ["猪肉"],
                "custom": ["快手菜", "老少皆宜"],
                "special": []
              },
              "external_recipes": [
                {"title": "下厨房·福鼎炝肉做法参考", "url": "https://www.xiachufang.com/recipe/100000/", "notes": "粉不要裹太厚"}
              ],
              "restaurant_links": [
                {"title": "老福鼎小吃店·招牌炝肉", "url": "https://www.dianping.com/shop/example", "notes": "不想自己做时点他家外卖，记得备注加醋"}
              ]
            },
            {
              "name": "某馆子必点水煮鱼",
              "notes": "专门记录馆子爱吃的菜，没有食材和步骤也可导入",
              "tags": {"cuisine": ["川菜"], "taste": ["麻辣"]},
              "restaurant_links": [
                {"title": "蜀香园·沸腾水煮活鱼", "url": "https://meituan.com/shop/example", "notes": "微辣少油，必加宽粉"}
              ]
            }
          ]
        }
        """;

    static final String AI_PROMPT = """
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
        """;
}
