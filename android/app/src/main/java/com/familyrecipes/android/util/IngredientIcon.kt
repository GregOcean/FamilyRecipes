package com.familyrecipes.android.util
import android.graphics.*
import android.graphics.drawable.Drawable

object IngredientIcon {
    fun drawable(name:String,category:String):Drawable {
        val value=name.lowercase()
        fun has(vararg terms:String)=terms.any{term->if(term.any{it.code>127})value.contains(term) else Regex("\\b"+Regex.escape(term)+"s?\\b").containsMatchIn(value)}
        val emoji=when {
            has("菠萝","凤梨","pineapple")->"🍍"
            has("茄子","eggplant","aubergine")->"🍆"
            has("牛奶","milk","酸奶","yogurt")->"🥛"
            has("鸡蛋","egg")->"🥚"
            has("胡萝卜","carrot")->"🥕"
            has("番茄","西红柿","tomato")->"🍅"
            has("土豆","potato")->"🥔"
            has("苹果","apple")->"🍎"
            has("米饭","大米","rice")->"🍚"
            has("面条","挂面","noodle","pasta")->"🍜"
            has("面包","bread")->"🍞"
            has("葱","小葱","香葱","scallion","green onion")->"🌿"
            has("香菜","cilantro","coriander")->"🌿"
            has("姜","生姜","ginger")->"🫚"
            has("蒜","大蒜","蒜瓣","garlic")->"🧄"
            has("香菇","蘑菇","菌菇","mushroom","shiitake")->"🍄"
            has("西兰花","西蓝花","broccoli")->"🥦"
            has("虾","明虾","虾仁","shrimp","prawn")->"🦐"
            has("腊肉","培根","bacon","cured meat")->"🥓"
            has("紫菜","海带","裙带菜","seaweed","nori","kelp")->"🌿"
            has("鸡腿","鸡翅","鸡肉","鸡","chicken")->"🍗"
            has("排骨","ribs")->"🍖"
            has("鱼","fish")->"🐟"
            has("豆腐","tofu","豆干","豆皮")->"🧊"
            has("辣椒","小米椒","chili","chilli")->"🌶️"
            has("青椒","彩椒","甜椒","bell pepper")->"🫑"
            has("黄瓜","cucumber")->"🥒"
            has("南瓜","pumpkin")->"🎃"
            has("玉米","corn")->"🌽"
            has("洋葱","onion")->"🧅"
            has("柠檬","lemon")->"🍋"
            has("香蕉","banana")->"🍌"
            has("草莓","strawberry")->"🍓"
            has("葡萄","grape")->"🍇"
            has("西瓜","watermelon")->"🍉"
            has("橙","orange")->"🍊"
            has("梨","pear")->"🍐"
            has("桃","peach")->"🍑"
            has("樱桃","cherry")->"🍒"
            has("酱油","生抽","老抽","料酒","蚝油","soy sauce","cooking wine","oyster sauce")->"🫙"
            has("醋","vinegar")->"🫙"
            has("油","oil")->"🫗"
            has("盐","糖","胡椒","调味","salt","sugar","pepper","seasoning")->"🧂"
            category.contains("肉")||category.contains("Meat",true)->"🥩"
            category.contains("水产")||category.contains("Seafood",true)->"🐟"
            category.contains("水果")||category.contains("Fruit",true)->"🍊"
            category.contains("调味")||category.contains("Condiment",true)->"🧂"
            category.contains("饮品")||category.contains("Beverage",true)->"🧃"
            category.contains("蔬菜")||category.contains("Vegetable",true)->"🥬"
            category.contains("菌菇")||category.contains("Mushroom",true)->"🍄"
            category.contains("豆制品")||category.contains("Tofu",true)->"🧊"
            category.contains("米面")||category.contains("主食")||category.contains("Grain",true)->"🍞"
            category.contains("蛋奶")||category.contains("Dairy",true)->"🧀"
            else->"🥣"
        }
        return object:Drawable(){val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{textAlign=Paint.Align.CENTER}
            override fun draw(canvas:Canvas){paint.textSize=bounds.height()*0.78f;val y=bounds.exactCenterY()-(paint.ascent()+paint.descent())/2;canvas.drawText(emoji,bounds.exactCenterX(),y,paint)}
            override fun setAlpha(alpha:Int){paint.alpha=alpha};override fun setColorFilter(filter:ColorFilter?){paint.colorFilter=filter};@Deprecated("Deprecated in Java") override fun getOpacity()=PixelFormat.TRANSLUCENT
        }
    }
}
