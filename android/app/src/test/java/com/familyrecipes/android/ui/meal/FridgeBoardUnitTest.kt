package com.familyrecipes.android.ui.meal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FridgeBoardUnitTest {
    @Test
    fun mapsFourMealSlotsIncludingLatenightAndLegacySnack() {
        assertEquals(MealFragment.MealSlot.BREAKFAST, MealFragment.MealSlot.fromDb("早餐"))
        assertEquals(MealFragment.MealSlot.LUNCH, MealFragment.MealSlot.fromDb("午餐"))
        assertEquals(MealFragment.MealSlot.DINNER, MealFragment.MealSlot.fromDb("晚餐"))
        assertEquals(MealFragment.MealSlot.LATENIGHT, MealFragment.MealSlot.fromDb("夜宵"))
        assertEquals(MealFragment.MealSlot.LATENIGHT, MealFragment.MealSlot.fromDb("加餐"))
        assertNull(MealFragment.MealSlot.fromDb(""))
    }

    @Test
    fun resolvesMarkerPenByKeyWithCharcoalFallback() {
        assertEquals(FridgePen.TERRACOTTA, FridgePen.fromKey("terracotta"))
        assertEquals(FridgePen.INDIGO, FridgePen.fromKey("INDIGO"))
        assertEquals(FridgePen.CHARCOAL, FridgePen.fromKey("unknown"))
        assertEquals(FridgePen.CHARCOAL, FridgePen.fromKey(null))
    }
}
