package com.familyrecipes.controller;

/** 批量导入格式示例，给用户和外部 AI 当模板。 */
final class ImportTemplates {
    private ImportTemplates() { }

    static final String EXAMPLE_JSON = """
        {
          "recipes": [
            {
              "name": "红菇蒸蛋",
              "ingredients": ["蛋"],
              "tags": {"dish_type": ["蛋"], "meal_time": ["早餐"]},
              "notes": "从小吃到大的早饭"
            },
            {
              "name": "炝肉汤",
              "ingredients": ["地瓜粉", "里脊肉", "花菜"],
              "steps": ["里脊肉裹地瓜粉", "下锅煮汤，加花菜和小白菜"],
              "tags": {"dish_type": ["汤"], "meal_time": ["正餐"]}
            }
          ]
        }
        """;

    static final String EXAMPLE_CSV = """
        菜名,食材,属性,时间,备注
        红菇蒸蛋,蛋,蛋,早餐,
        炝肉汤,地瓜粉里脊肉(花菜/小白菜),汤,正餐,外婆的做法
        """;
}
