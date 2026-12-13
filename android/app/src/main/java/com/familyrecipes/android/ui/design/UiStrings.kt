package com.familyrecipes.android.ui.design

import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import com.familyrecipes.android.FamilyRecipesApp
import com.familyrecipes.android.R
import java.util.Locale

/** Uses the selected app locale without translating user-created content. */
object UiStrings {
    fun isEnglish(): Boolean {
        val locales = AppCompatDelegate.getApplicationLocales()
        val lang = if (!locales.isEmpty) locales[0]?.language else Locale.getDefault().language
        return lang == "en"
    }

    fun currentLocale(): Locale = if (isEnglish()) Locale.ENGLISH else Locale.SIMPLIFIED_CHINESE

    fun f(id: Int, vararg args: Any?): String = String.format(currentLocale(), s(id), *args)

    fun domain(value: String): String {
        val trimmed = value.trim()
        return when (trimmed) {
            "甜" -> s(R.string.taste_sweet)
            "麻" -> s(R.string.taste_numbing)
            "苦" -> s(R.string.taste_bitter)
            "臭" -> s(R.string.taste_pungent)
            "咸" -> s(R.string.taste_salty)
            "酸" -> s(R.string.enum_778b84eb)
            "辣" -> s(R.string.enum_2134a402)
            "酸辣" -> s(R.string.enum_32525fa1)
            "酸爽" -> s(R.string.taste_tangy)
            "香辣" -> s(R.string.taste_spicy_aromatic)
            "酸甜" -> s(R.string.taste_sweet_sour)
            "麻辣" -> s(R.string.taste_mala)
            "清淡" -> s(R.string.enum_ee489f03)
            "鲜香", "咸鲜" -> s(R.string.enum_8d8d8a5a)
            "早餐" -> s(R.string.enum_edb33656)
            "午餐" -> s(R.string.enum_3cc4b779)
            "晚餐" -> s(R.string.enum_96a6ae14)
            "夜宵" -> s(R.string.meal_slot_latenight)
            "加餐", "点心" -> s(R.string.enum_601c4270)
            "简单" -> s(R.string.enum_d517acb6)
            "较易" -> s(R.string.enum_bee8c357)
            "适中" -> s(R.string.enum_24ebacb2)
            "较难" -> s(R.string.enum_de4d8ec4)
            "困难" -> s(R.string.enum_d6f39fd5)
            "封面" -> s(R.string.enum_41231061)
            "步骤图" -> s(R.string.enum_0d5635de)
            "待分类" -> s(R.string.enum_a9ad622c)
            "常温" -> s(R.string.receipt_room)
            "冷藏", "冰箱冷藏" -> s(R.string.receipt_cold)
            "冷冻", "冰箱冷冻" -> s(R.string.receipt_frozen)
            else -> if (isEnglish()) englishDomainFallback(trimmed) else trimmed
        }
    }

    private fun englishDomainFallback(v: String): String = when (v) {
        "夜宵" -> "Late-night"
        "正餐" -> "Main meal"
        "汤", "羹" -> "Soup"
        "热菜" -> "Hot dish"
        "凉菜" -> "Cold dish"
        "炒菜" -> "Stir-fry"
        "主食", "米面" -> "Grains & Pasta"
        "面点" -> "Noodles & Pastry"
        "甜品", "糕点" -> "Dessert"
        "家常菜" -> "Home-style"
        "快手菜", "快手" -> "Quick"
        "下饭菜" -> "Savory"
        "蔬菜" -> "Vegetables"
        "肉类", "肉禽", "禽肉" -> "Meat & Poultry"
        "猪肉" -> "Pork"
        "牛肉" -> "Beef"
        "鸡肉" -> "Chicken"
        "水产", "海鲜", "鱼虾" -> "Seafood"
        "水果" -> "Fruit"
        "蛋奶", "乳制品", "蛋类" -> "Eggs & Dairy"
        "豆制品" -> "Tofu & Soy"
        "菌菇" -> "Mushrooms"
        "调料", "调味品", "调味料" -> "Condiments"
        "干货", "杂粮" -> "Dry Goods"
        "饮品", "饮料" -> "Drinks"
        "零食", "坚果" -> "Snacks & Nuts"
        "熟食", "速食" -> "Ready-to-Eat"
        "其他" -> "Other"
        "橱柜" -> "Pantry"
        else -> v
    }

    fun kitchenName(value: String): String =
        if (value == "私人厨房" || value == "我的厨房" || value == "个人厨房")
            s(R.string.default_kitchen_name)
        else value

    fun s(id: Int): String {
        val app = FamilyRecipesApp.instance
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return app.getString(id)
        val config = Configuration(app.resources.configuration)
        config.setLocale(locales[0])
        return app.createConfigurationContext(config).getString(id)
    }
}
