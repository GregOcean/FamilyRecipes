package com.familyrecipes.android.util

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * 食材图标：按名称/别名匹配，再用食材分类兜底。
 *
 * 之前未命中的食材统一画成碗，列表里会出现大量重复的 🥣。
 * 这里把常用食材补全，并保证每个已知分类都有可辨认的兜底图标。
 */
object IngredientIcon {
    /** 纯映射函数，便于单元测试覆盖缺失/错误图标。 */
    fun emojiFor(name: String, category: String): String {
        val value = name.lowercase()
        fun has(vararg terms: String) = terms.any { term ->
            if (term.any { it.code > 127 }) value.contains(term)
            else Regex("\\b" + Regex.escape(term) + "s?\\b").containsMatchIn(value)
        }

        return when {
            // 复合食材要先于它的原料判断，例如鱼豆腐不是豆腐、番茄酱不是番茄。
            has("调料", "调味料") -> "🧂"
            has("鱼豆腐", "鱼丸", "虾丸", "牛肉丸", "猪肉丸", "鸡肉丸", "鱼饼", "甜不辣", "fish ball", "fish cake") -> "🍢"
            has("蟹味菇", "鸡腿菇", "鸡枞菌", "羊肚菌", "牛肝菌") -> "🍄"
            has("牛油果", "avocado") -> "🥑"
            // 豆制品和豆类要分开：豆腐不是鱼板，豆浆不是豆腐。
            has("豆浆", "豆奶", "soy milk") -> "🥛"
            has("豆腐乳", "腐乳", "南乳") -> "🥫"
            has("豆腐", "豆干", "豆皮", "千张", "油豆腐", "豆腐泡", "素鸡", "腐竹", "纳豆", "tofu", "bean curd") -> "🧊"
            has("红豆", "绿豆", "黄豆", "黑豆", "鹰嘴豆", "芸豆", "白芸豆", "腰豆", "beans") -> "🫘"
            has("土豆淀粉", "玉米淀粉", "木薯淀粉", "小麦淀粉") -> "🌾"
            has("面包糠", "breadcrumb") -> "🌾"
            has("鸡精") -> "🧂"
            has("辣椒粉", "辣椒面", "chili powder") -> "🧂"
            has("姜", "生姜", "南姜", "ginger") -> "🫚"
            has("蒜苗", "蒜薹", "蒜黄") -> "🥬"
            has("蒜", "大蒜", "蒜瓣", "garlic") -> "🧄"
            has("紫菜", "海带", "裙带菜", "昆布", "seaweed", "kelp", "nori") -> "🍃"
            has("红枣", "桂圆", "枸杞") -> "🫘"
            has("莲子", "百合", "陈皮", "香叶", "八角", "桂皮", "草果", "丁香", "肉豆蔻", "小茴香", "青花椒") -> "🌿"
            has("番茄酱", "意面番茄酱", "ketchup", "tomato sauce") -> "🥫"
            has("辣椒油", "chili oil") -> "🫗"
            has("茶油", "tea oil") -> "🫗"
            has("蒸鱼豉油", "鱼露", "虾酱", "蚝油", "酱油", "生抽", "老抽", "日式酱油", "soy sauce", "fish sauce", "oyster sauce") -> "🫙"
            has("醋", "vinegar") -> "🫙"
            has("料酒", "黄酒", "米酒", "味醂", "cooking wine", "mirin", "sake") -> "🍶"
            has("芝麻油", "花生油", "橄榄油", "玉米油", "菜籽油", "猪油", "食用油", "辣椒油", "oil") -> "🫗"
            has("黄油", "butter") -> "🧈"
            has("油条") -> "🥖"
            has("油面筋") -> "🍥"
            has("油") -> "🫗"
            has("蜂蜜", "honey") -> "🍯"
            has("花生", "peanut") -> "🥜"
            has("杏仁", "腰果", "核桃", "开心果", "榛子", "夏威夷果", "松子", "瓜子", "almond", "cashew", "walnut", "pistachio") -> "🥜"
            has("葡萄干", "蔓越莓干", "raisin", "cranberry") -> "🍇"
            has("薯片", "饼干", "锅巴", "chip", "cookie", "cracker") -> "🍪"
            has("海苔", "nori") -> "🍃"
            has("芝麻", "sesame") -> "🌰"
            has("椰奶", "椰浆", "coconut milk") -> "🥥"

            // 蛋奶
            has("鸡蛋", "鸭蛋", "鹌鹑蛋", "咸鸭蛋", "松花蛋", "皮蛋", "egg") -> "🥚"
            has("牛奶", "纯牛奶", "酸奶", "酸奶油", "淡奶油", "炼乳", "奶粉", "milk", "yogurt", "cream") -> "🥛"
            has("奶酪", "芝士", "干酪", "奶油奶酪", "cheese", "parmesan", "cheddar", "mozzarella") -> "🧀"

            // 肉禽
            has("培根", "烟熏肉", "bacon") -> "🥓"
            has("腊肉", "腊肠", "火腿", "香肠", "sausage", "ham", "cured meat") -> "🌭"
            has("鸡腿", "鸡翅", "鸡爪", "鸡肉", "鸡胸", "鸡骨架", "鸡心", "鸡肝", "鸡胗", "鸡", "chicken") -> "🍗"
            has("鸭", "鹅", "鹌鹑", "duck", "goose", "quail") -> "🍗"
            has("鸭血", "猪血", "血旺", "blood tofu") -> "🩸"
            has("猪蹄", "猪尾巴", "排骨", "羊蝎子", "牛尾", "牛骨", "猪骨", "筒骨", "脊骨", "ribs", "oxtail") -> "🍖"
            has("牛", "羊", "猪", "兔", "肉", "beef", "pork", "lamb", "mutton", "rabbit", "meat") -> "🥩"

            // 水产
            has("虾", "龙虾", "虾仁", "虾皮", "虾米", "shrimp", "prawn", "lobster") -> "🦐"
            has("蟹", "螃蟹", "大闸蟹", "梭子蟹", "蟹肉", "蟹柳", "蟹肉棒", "crab") -> "🦀"
            has("鱼籽", "鱼子", "fish roe") -> "🐟"
            has("蛤蜊", "扇贝", "生蚝", "青口", "鲍鱼", "贝柱", "干贝", "clam", "scallop", "oyster", "mussel", "abalone") -> "🦪"
            has("鱿鱼", "章鱼", "墨鱼", "海参", "squid", "octopus", "cuttlefish", "sea cucumber") -> "🦑"
            has("鱼", "三文鱼", "鳕鱼", "带鱼", "鲈鱼", "草鱼", "鲫鱼", "黄鱼", "鳗鱼", "泥鳅", "黄鳝", "fish", "salmon", "cod") -> "🐟"

            // 蔬菜菌菇
            has("西兰花", "西蓝花", "菜花", "花椰菜", "broccoli", "cauliflower") -> "🥦"
            has("胡萝卜", "carrot") -> "🥕"
            has("番茄", "西红柿", "tomato") -> "🍅"
            has("土豆", "马铃薯", "potato") -> "🥔"
            has("红薯", "地瓜", "芋头", "山药", "莲藕", "荸荠", "慈菇", "茭白", "莴笋", "白萝卜", "萝卜", "sweet potato", "taro", "lotus root", "radish") -> "🥔"
            has("竹笋", "笋", "bamboo shoot") -> "🎍"
            has("茄子", "eggplant", "aubergine") -> "🍆"
            has("南瓜", "pumpkin") -> "🎃"
            has("黄瓜", "丝瓜", "苦瓜", "冬瓜", "西葫芦", "佛手瓜", "秋葵", "cucumber", "zucchini", "okra", "gourd") -> "🥒"
            has("玉米", "corn") -> "🌽"
            has("洋葱", "onion") -> "🧅"
            has("青椒", "彩椒", "尖椒", "甜椒", "bell pepper") -> "🫑"
            has("辣椒", "小米椒", "干辣椒", "剁椒", "泡椒", "野山椒", "chili", "chilli") -> "🌶️"
            has("蘑菇", "香菇", "口蘑", "平菇", "杏鲍菇", "金针菇", "茶树菇", "蟹味菇", "白玉菇", "猴头菇", "木耳", "银耳", "mushroom", "shiitake", "wood ear") -> "🍄"
            has("白菜", "大白菜", "小白菜", "娃娃菜", "上海青", "菠菜", "生菜", "油麦菜", "芹菜", "香菜", "茼蒿", "荠菜", "苋菜", "菜心", "芥蓝", "空心菜", "韭菜", "韭黄", "蒜苗", "大葱", "香葱", "葱", "欧芹", "罗勒", "薄荷", "百里香", "迷迭香", "香茅", "马齿苋", "spinach", "lettuce", "celery", "cilantro", "coriander", "scallion", "leek", "basil", "mint", "thyme", "rosemary") -> "🥬"
            has("豆角", "四季豆", "豇豆", "扁豆", "荷兰豆", "豌豆", "毛豆", "蚕豆", "绿豆芽", "黄豆芽", "豆芽", "bean", "pea") -> "🫛"
            has("紫甘蓝", "卷心菜", "抱子甘蓝", "甘蓝", "cabbage", "kale") -> "🥬"
            has("芦笋", "asparagus") -> "🌱"

            // 水果
            has("菠萝", "凤梨", "pineapple") -> "🍍"
            has("苹果", "apple") -> "🍎"
            has("香蕉", "banana") -> "🍌"
            has("葡萄", "提子", "grape") -> "🍇"
            has("草莓", "strawberry") -> "🍓"
            has("西瓜", "watermelon") -> "🍉"
            has("橙", "橘子", "orange", "tangerine") -> "🍊"
            has("柠檬", "lemon") -> "🍋"
            has("梨", "pear") -> "🍐"
            has("桃", "peach") -> "🍑"
            has("樱桃", "cherry") -> "🍒"
            has("芒果", "mango") -> "🥭"
            has("蓝莓", "blueberry") -> "🫐"
            has("牛油果", "avocado") -> "🥑"
            has("椰子", "coconut") -> "🥥"
            has("哈密瓜", "甜瓜", "火龙果", "榴莲", "melon", "dragon fruit", "durian") -> "🍈"
            has("柿子", "persimmon") -> "🍊"
            has("石榴", "pomegranate") -> "🍎"
            has("杨梅", "荔枝", "龙眼", "lychee", "longan") -> "🍇"
            has("柚子", "葡萄柚", "pomelo", "grapefruit") -> "🍊"

            // 米面主食
            has("面条", "挂面", "乌冬面", "意大利面", "荞麦面", "米粉", "粉丝", "粉条", "河粉", "noodle", "pasta", "udon", "rice noodle") -> "🍜"
            has("面包", "吐司", "bread", "toast") -> "🍞"
            has("饺子", "馄饨", "春卷", "包子", "馒头", "花卷", "年糕", "饺子皮", "馄饨皮", "春卷皮", "dumpling", "wonton", "bun", "rice cake") -> "🥟"
            has("米饭", "大米", "小米", "糯米", "薏米", "燕麦", "玉米面", "淀粉", "面粉", "粘米粉", "糯米粉", "面包糠", "rice", "flour", "oat", "starch", "breadcrumb") -> "🌾"
            has("面筋", "seitan") -> "🍥"

            // 调味料/干货
            has("盐", "糖", "冰糖", "红糖", "白砂糖", "味精", "鸡精", "胡椒", "五香粉", "十三香", "咖喱粉", "孜然", "花椒", "辣椒粉", "泡打粉", "酵母", "调味", "salt", "sugar", "pepper", "seasoning", "spice", "cumin", "paprika") -> "🧂"
            has("豆豉", "腐乳", "南乳", "豆瓣酱", "甜面酱", "柱侯酱", "沙茶酱", "海鲜酱", "芝麻酱", "花生酱", "蛋黄酱", "沙拉酱", "烧烤酱", "照烧酱", "咖喱酱", "fermented bean", "hoisin", "char siu", "satay") -> "🥫"
            has("酱", "豆瓣", "南乳", "豆腐乳", "味噌", "sauce", "paste", "miso", "gochujang") -> "🥫"
            has("水", "water") -> "💧"

            // 饮品
            has("可乐", "雪碧", "汽水", "soda", "cola", "sprite") -> "🥤"
            has("咖啡", "coffee") -> "☕"
            has("茶", "tea") -> "🍵"
            has("果汁", "juice") -> "🧃"
            has("啤酒", "白酒", "红酒", "葡萄酒", "beer", "wine") -> "🍶"

            // 分类兜底
            category.contains("肉") || category.contains("Meat", true) || category.contains("禽", true) -> "🥩"
            category.contains("水产") || category.contains("Seafood", true) || category.contains("Fish", true) -> "🐟"
            category.contains("水果") || category.contains("Fruit", true) -> "🍎"
            category.contains("调味") || category.contains("Condiment", true) || category.contains("Seasoning", true) -> "🧂"
            category.contains("饮品") || category.contains("Beverage", true) -> "🧃"
            category.contains("蔬菜") || category.contains("Vegetable", true) -> "🥬"
            category.contains("菌菇") || category.contains("Mushroom", true) -> "🍄"
            category.contains("豆制品") || category.contains("Tofu", true) -> "🧊"
            category.contains("米面") || category.contains("主食") || category.contains("Grain", true) -> "🌾"
            category.contains("蛋奶") || category.contains("Dairy", true) || category.contains("Egg", true) -> "🥚"
            category.contains("干货") || category.contains("杂粮") || category.contains("Dry", true) -> "🌾"
            category.contains("熟食") || category.contains("速食") || category.contains("Prepared", true) -> "🍱"
            category.contains("零食") || category.contains("坚果") || category.contains("Snack", true) || category.contains("Nut", true) -> "🥜"
            else -> "🍽️"
        }
    }

    fun drawable(name: String, category: String): Drawable {
        val emoji = emojiFor(name, category)
        return object : Drawable() {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
            override fun draw(canvas: Canvas) {
                paint.textSize = bounds.height() * 0.78f
                val y = bounds.exactCenterY() - (paint.ascent() + paint.descent()) / 2
                canvas.drawText(emoji, bounds.exactCenterX(), y, paint)
            }
            override fun setAlpha(alpha: Int) { paint.alpha = alpha }
            override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
            @Deprecated("Deprecated in Java")
            override fun getOpacity() = PixelFormat.TRANSLUCENT
        }
    }
}
