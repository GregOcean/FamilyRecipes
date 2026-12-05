package com.familyrecipes.android.util

import org.junit.Assert.assertEquals
import org.junit.Test

class IngredientIconTest {
    @Test fun compoundIngredientsDoNotFallBackToTheirBase() {
        assertEquals("🍢", IngredientIcon.emojiFor("鱼豆腐", "豆制品"))
        assertEquals("🥫", IngredientIcon.emojiFor("豆腐乳", "调味料"))
        assertEquals("🥫", IngredientIcon.emojiFor("番茄酱", "调味料"))
        assertEquals("🫗", IngredientIcon.emojiFor("茶油", "调味料"))
    }

    @Test fun tofuAndBeansHaveDistinctIcons() {
        assertEquals("🧊", IngredientIcon.emojiFor("北豆腐", "豆制品"))
        assertEquals("🥛", IngredientIcon.emojiFor("无糖豆浆", "豆制品"))
        assertEquals("🫘", IngredientIcon.emojiFor("红豆", "干货杂粮"))
    }

    @Test fun categoriesFallBackToSomethingRecognizable() {
        assertEquals("🥜", IngredientIcon.emojiFor("未知坚果", "零食坚果"))
        assertEquals("🥬", IngredientIcon.emojiFor("未知青菜", "蔬菜菌菇"))
        assertEquals("🧊", IngredientIcon.emojiFor("未知豆制品", "豆制品"))
        assertEquals("🍽️", IngredientIcon.emojiFor("未知食材", "未知分类"))
    }

    @Test fun commonIngredientsKeepStableIcons() {
        assertEquals("🥦", IngredientIcon.emojiFor("西兰花", "蔬菜菌菇"))
        assertEquals("🧄", IngredientIcon.emojiFor("大蒜", "蔬菜菌菇"))
        assertEquals("🐟", IngredientIcon.emojiFor("鳕鱼", "水产"))
        assertEquals("🌶️", IngredientIcon.emojiFor("剁椒", "调味料"))
        assertEquals("🫗", IngredientIcon.emojiFor("食用油", "调味料"))
        assertEquals("🧈", IngredientIcon.emojiFor("无盐黄油", "蛋奶"))
        assertEquals("🧂", IngredientIcon.emojiFor("水煮鱼调料", "调味料"))
    }
}
