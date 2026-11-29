package com.familyrecipes.android.ui.design
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.fridge.*
import com.familyrecipes.android.ui.meal.MealEditorActivity
import com.familyrecipes.android.ui.settings.SettingsActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Run against the disposable local QA server; never production. */
@RunWith(AndroidJUnit4::class)
class StaplesAndMenusTest {
 private val ins=InstrumentationRegistry.getInstrumentation()
 private val args=InstrumentationRegistry.getArguments()
 private fun setup(){
  require(!args.getString("qaToken").isNullOrBlank())
  ins.runOnMainSync{
   PreferenceManager.baseUrl="http://10.0.2.2:8089/"
   PreferenceManager.saveLoginInfo(args.getString("qaToken")!!,90001,"qa@test.example","QA cook")
   PreferenceManager.currentKitchenId=args.getString("qaKitchen")!!.toLong()
   ApiClient.init(ins.targetContext)
  }
 }
 private fun texts(v:View):List<TextView> = (if(v is TextView)listOf(v)else emptyList())+(if(v is ViewGroup)(0 until v.childCount).flatMap{texts(v.getChildAt(it))}else emptyList())
 private fun <T:android.app.Activity> waitFor(s:ActivityScenario<T>,predicate:(T)->Boolean){for(i in 0..80){var yes=false;s.onActivity{yes=predicate(it)};if(yes)return;Thread.sleep(250)};fail("Screen did not load")}
 private fun capture(a:android.app.Activity,name:String){val v=a.findViewById<View>(android.R.id.content);val bitmap=android.graphics.Bitmap.createBitmap(v.width,v.height,android.graphics.Bitmap.Config.ARGB_8888);v.draw(android.graphics.Canvas(bitmap));java.io.File(a.filesDir,name).outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
 @Test fun ingredientFormAndStaplePhotoAndUnifiedMenu(){
  setup()
  ActivityScenario.launch<AddIngredientActivity>(Intent(ins.targetContext,AddIngredientActivity::class.java)).use{s->
   waitFor(s){texts(it.findViewById(android.R.id.content)).any{v->v.text.toString()==it.getString(R.string.inventory_add_photo)}}
   s.onActivity{a->val all=texts(a.findViewById(android.R.id.content));assertFalse(all.any{it.text.toString()==a.getString(R.string.inventory_item_scan)});assertFalse(all.any{it.text.toString()==a.getString(R.string.inventory_use_estimate)});assertFalse(all.any{it.visibility==View.VISIBLE&&it.text.toString()==a.getString(R.string.inventory_remove_photo)});capture(a,"qa-ingredient.png")}
  }
  ActivityScenario.launch<StaplesActivity>(Intent(ins.targetContext,StaplesActivity::class.java).putExtra("staple_id",args.getString("qaStaple")!!.toLong())).use{s->
   waitFor(s){texts(it.findViewById(android.R.id.content)).any{v->v.text.toString()==it.getString(R.string.staple_share)}}
   Thread.sleep(1000)
   s.onActivity{a->val all=texts(a.findViewById(android.R.id.content));assertTrue(all.any{it.text.contains("Garlic chili")});assertTrue(all.any{it.text.toString()==a.getString(R.string.staple_stock)});capture(a,"qa-staple.png")}
  }
  ActivityScenario.launch<MealEditorActivity>(Intent(ins.targetContext,MealEditorActivity::class.java)).use{s->
   waitFor(s){texts(it.findViewById(android.R.id.content)).any{v->v.text.toString()==it.getString(R.string.menu_save)}}
   s.onActivity{a->val all=texts(a.findViewById(android.R.id.content));assertTrue(all.any{it.text.toString()==a.getString(R.string.menu_title)});assertTrue(all.any{it.text.toString()==a.getString(R.string.menu_shopping)});assertFalse(all.any{it.text.toString()==a.getString(R.string.ui_954408d0e5)});capture(a,"qa-menu.png")}
  }
 }
 @Test fun guestSettingsHasNoReminderLogin(){
  setup()
  ins.runOnMainSync{PreferenceManager.clearUserData()}
  try{
   ActivityScenario.launch<SettingsActivity>(Intent(ins.targetContext,SettingsActivity::class.java)).use{s->
    waitFor(s){texts(it.findViewById(android.R.id.content)).any{v->v.text.toString()==it.getString(R.string.ui_e366ccf155)}}
    Thread.sleep(500)
    s.onActivity{a->val all=texts(a.findViewById(android.R.id.content));assertFalse(all.any{it.visibility==View.VISIBLE&&(it.text.contains("Sign in to")||it.text.contains("登录后"))});capture(a,"qa-settings-guest.png")}
   }
  }finally{setup()}
 }
}
