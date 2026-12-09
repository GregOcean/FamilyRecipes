package com.familyrecipes.android.ui.fridge
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.*
import com.familyrecipes.android.data.model.*
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.util.*
import com.bumptech.glide.Glide
import com.google.gson.Gson
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File

class StaplesActivity:AppCompatActivity(){
 private val account=LocalStore.account
 private val api get()=ApiClient.getAccountService(account)
 private var kitchen=PreferenceManager.currentKitchenId
 private lateinit var root:LinearLayout
 private var model:KitchenStaple?=null
 private var editing=false
 private var busy=false
 private var draftKey=""
 private var selecting=false
 private val selected=linkedSetOf<Long>()
 private val density get()=resources.displayMetrics.density
 private fun dp(n:Int)=(density*n).toInt()
 private val gallery=registerForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)runTask{
  val file=InventoryImages.copy(this@StaplesActivity,uri)
  try {val url=Ui.data(api.uploadImage(MultipartBody.Part.createFormData("file",file.name,file.asRequestBody("image/jpeg".toMediaType())),"inventory"));model=model!!.copy(images=model!!.images+url);persist();editor()}
  finally{file.delete()}
 }}
 override fun onCreate(state:Bundle?){super.onCreate(state);if(!AuthUtil.requireLogin(this)){finish();return};root=Ui.box(this);setContentView(Ui.scroll(this,root));
  kitchen=state?.getLong("kitchen")?.takeIf{it>0}?:kitchen
  runTask{
   if(kitchen==null)kitchen=Ui.data(api.getKitchens()).firstOrNull()?.id
   val id=intent.getLongExtra("staple_id",0)
   draftKey="staple:$kitchen:$id"
   val saved=LocalStore.instance.records().get(account,"draft",draftKey)
   if(state?.getBoolean("editing")==true||intent.getBooleanExtra("new",false)){
    model=saved?.let{Gson().fromJson(it,KitchenStaple::class.java)}?:KitchenStaple(kitchenId=kitchen,name=intent.getStringExtra("name").orEmpty(),ingredientId=intent.getLongExtra("ingredient_id",0).takeIf{it>0},images=listOfNotNull(intent.getStringExtra("image")))
    editor()
   }else if(id>0){model=Ui.data(api.staple(id));detail()}else listing()
  }
 }
 override fun onSaveInstanceState(s:Bundle){s.putBoolean("editing",editing);kitchen?.let{s.putLong("kitchen",it)};super.onSaveInstanceState(s)}
 private fun persist(){if(editing&&model!=null)DraftWrites.put(account,draftKey,Gson().toJson(model))}
 override fun onStop(){persist();super.onStop()}
 private fun header(title:Int, trailing:View?=null){
  root.removeAllViews()
  root.addView(Ui.row(this).apply{
   addView(Ui.back(this@StaplesActivity){finish()})
   addView(Ui.text(this@StaplesActivity,getString(title),21f,true),LinearLayout.LayoutParams(0,-2,1f))
   trailing?.let{addView(it)}
  })
 }
 private fun runTask(block:suspend ()->Unit){if(busy)return;busy=true;lifecycleScope.launch{try{block()}catch(e:CancellationException){throw e}catch(e:Exception){Ui.toast(this@StaplesActivity,e);if(root.childCount==0)root.addView(Ui.button(this@StaplesActivity,getString(R.string.social_retry)){recreate()})}finally{busy=false}}}

 private fun selectionBar(){
  val bar=Ui.row(this).apply{setPadding(0,dp(4),0,dp(8))}
  bar.addView(Ui.text(this,getString(R.string.batch_selected,selected.size),14f,true).apply{setPadding(0,0,dp(8),0)},LinearLayout.LayoutParams(0,-2,1f))
  bar.addView(Ui.pillButton(this,getString(if(selected.size==currentIds().size&&currentIds().isNotEmpty())R.string.batch_clear_all else R.string.batch_select_all)){
   if(selected.size==currentIds().size)selected.clear() else selected.addAll(currentIds())
   reload()
  },LinearLayout.LayoutParams(-2,-2).apply{marginEnd=dp(6)})
  bar.addView(Ui.pillButton(this,getString(R.string.batch_share)){shareSelected()},LinearLayout.LayoutParams(-2,-2).apply{marginEnd=dp(6)})
  val delete=Ui.pillButton(this,getString(R.string.batch_delete)){deleteSelected()}.apply{setTextColor(android.graphics.Color.rgb(179,38,30))}
  bar.addView(delete)
  root.addView(bar,LinearLayout.LayoutParams(-1,-2))
 }
 private fun reload(fetch:Boolean=false){lifecycleScope.launch{listing(fetch)}}
 private var loaded:List<KitchenStaple> = emptyList()
 private fun currentIds()=loaded.mapNotNull{it.id}

 private suspend fun listing(fetch:Boolean=true){
  editing=false
  val scrollY=(root.parent as? ScrollView)?.scrollY?:0
  header(R.string.staples_title,
   if(selecting) Ui.pillButton(this,getString(R.string.batch_cancel)){selecting=false;selected.clear();reload()}
   else Ui.pillButton(this,getString(R.string.batch_select)){selecting=true;selected.clear();reload()})
  root.addView(Ui.button(this,getString(R.string.staple_new),true){
   selecting=false;selected.clear();runTask{draftKey="staple:$kitchen:0";model=LocalStore.instance.records().get(account,"draft",draftKey)?.let{Gson().fromJson(it,KitchenStaple::class.java)}?:KitchenStaple(kitchenId=kitchen);editor()}
  })
  if(selecting)selectionBar()
  if(fetch||loaded.isEmpty())loaded=Ui.data(api.staples(requireNotNull(kitchen)))
  if(loaded.isEmpty())root.addView(Ui.text(this,getString(R.string.staple_empty)))
  loaded.forEach{s->
   val card=Ui.card(this)
   val row=Ui.row(this)
   if(selecting){
    val check=CheckBox(this).apply{isChecked=selected.contains(s.id);isClickable=false;isFocusable=false}
    row.addView(check,LinearLayout.LayoutParams(dp(36),dp(48)).apply{gravity=Gravity.CENTER_VERTICAL})
   }
   val thumb=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP;contentDescription=s.name;setBackgroundColor(getColor(R.color.primary_light))}
   val size=dp(92);row.addView(thumb,LinearLayout.LayoutParams(size,size))
   Glide.with(this).load(MediaImages.model(s.images.firstOrNull())).placeholder(R.drawable.placeholder_recipe).error(R.drawable.placeholder_recipe).centerCrop().into(thumb)
   val text=Ui.box(this,4);text.addView(Ui.text(this,s.name,17f,true));if(s.brand.isNotBlank())text.addView(Ui.text(this,s.brand,14f));text.addView(Ui.text(this,resources.getQuantityString(R.plurals.staple_photo_count,s.images.size,s.images.size),13f).apply{setTextColor(Ui.muted)})
   row.addView(text,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(14)})
   if(!selecting){
    val more=AppCompatImageButton(this).apply{
     setImageResource(R.drawable.ic_more_vert)
     imageTintList=android.content.res.ColorStateList.valueOf(Ui.ink)
     contentDescription=getString(R.string.batch_more)
     setBackgroundColor(android.graphics.Color.TRANSPARENT)
     setPadding(dp(9),dp(9),dp(9),dp(9))
     setOnClickListener{itemActions(s)}
    }
    row.addView(more,LinearLayout.LayoutParams(dp(40),dp(40)).apply{gravity=Gravity.CENTER_VERTICAL})
   }
   card.addView(row)
   card.setOnClickListener{
    if(selecting){s.id?.let{id->if(!selected.remove(id))selected.add(id)};reload()}
    else{selecting=false;selected.clear();model=s;detail()}
   }
   root.addView(card)
  }
  if(scrollY>0)root.post{(root.parent as? ScrollView)?.scrollTo(0,scrollY)}
 }

 private fun itemActions(s:KitchenStaple){
  val actions=mutableListOf<Pair<String,()->Unit>>()
  actions.add(getString(R.string.staple_stock) to {startActivity(Intent(this,AddIngredientActivity::class.java).putExtra("staple_id",s.id))})
  actions.add(getString(R.string.staple_share) to {chooseGroup(listOf(s))})
  actions.add(getString(R.string.staple_share_external) to {shareExternal(s)})
  if(s.editable){
   actions.add(getString(R.string.staple_edit) to {selecting=false;selected.clear();draftKey="staple:${s.kitchenId}:${s.id}";model=s;editor()})
   actions.add(getString(R.string.staple_delete) to {
    AlertDialog.Builder(this).setMessage(R.string.staple_delete_confirm).setNegativeButton(android.R.string.cancel,null)
     .setPositiveButton(android.R.string.ok){_,_->runTask{Ui.data(api.deleteStaple(s.id!!));listing()}}.show()
   })
  }else{
   actions.add(getString(R.string.staple_copy) to {runTask{model=Ui.data(api.copyStaple(s.id!!,requireNotNull(kitchen)));detail()}})
  }
  Ui.chooseSheet(this,s.name,actions.map{it.first}){picked->picked.firstOrNull()?.let{actions.getOrNull(it)?.second?.invoke()}}
 }

 private fun shareSelected(){
  if(selected.isEmpty()){Toast.makeText(this,R.string.batch_nothing_selected,Toast.LENGTH_SHORT).show();return}
  val items=loaded.filter{it.id!=null && selected.contains(it.id)}
  chooseGroup(items)
 }
 private fun chooseGroup(items:List<KitchenStaple>){runTask{
  if(items.isEmpty())return@runTask
  val groups=Ui.data(api.getGroupsList())
  if(groups.isEmpty()){Toast.makeText(this@StaplesActivity,R.string.staple_no_group,Toast.LENGTH_SHORT).show();return@runTask}
  Ui.chooseSheet(this@StaplesActivity,if(items.size==1)getString(R.string.staple_share) else getString(R.string.batch_share_confirm,items.size),groups.map{it.name}){picked->
   val i=picked.firstOrNull()?:return@chooseSheet
   runTask{
    var ok=0;var fail=0
    items.forEach{s->runCatching{Ui.data(api.shareStaple(requireNotNull(s.id),ChatShareRequest(requireNotNull(groups[i].id),java.util.UUID.randomUUID().toString())))}.onSuccess{ok++}.onFailure{fail++}}
    Toast.makeText(this@StaplesActivity,getString(if(fail==0)R.string.batch_done_count else R.string.batch_failed_count,if(fail==0)ok else fail),Toast.LENGTH_SHORT).show()
    selecting=false;selected.clear();reload(true)
   }
  }
 }}
 private fun deleteSelected(){
  if(selected.isEmpty()){Toast.makeText(this,R.string.batch_nothing_selected,Toast.LENGTH_SHORT).show();return}
  val ids=selected.toList()
  AlertDialog.Builder(this).setMessage(getString(R.string.batch_delete_confirm,ids.size))
   .setNegativeButton(android.R.string.cancel,null)
   .setPositiveButton(android.R.string.ok){_,_->runTask{
    var ok=0;var fail=0
    ids.forEach{id->runCatching{Ui.data(api.deleteStaple(id))}.onSuccess{ok++}.onFailure{fail++}}
    Toast.makeText(this@StaplesActivity,getString(if(fail==0)R.string.batch_done_count else R.string.batch_failed_count,if(fail==0)ok else fail),Toast.LENGTH_SHORT).show()
    selecting=false;selected.clear();listing()
   }}.show()
 }
 private fun shareExternal(s:KitchenStaple){runTask{
  val share=Ui.data(api.publicShareStaple(requireNotNull(s.id)))
  val url=ApiClient.publicShareUrl(share.path)
  val send=Intent(Intent.ACTION_SEND).apply{
   type="text/plain"
   putExtra(Intent.EXTRA_SUBJECT,s.name)
   putExtra(Intent.EXTRA_TEXT,getString(R.string.staple_share_public_message,s.name,url))
  }
  startActivity(Intent.createChooser(send,getString(R.string.staple_share_external)))
 }}

 private fun photo(parent:LinearLayout,url:String?){if(url==null)return;val image=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP;contentDescription=model?.name};parent.addView(image,LinearLayout.LayoutParams(-1,dp(160)));Glide.with(this).load(MediaImages.model(url)).placeholder(R.drawable.placeholder_recipe).error(R.drawable.placeholder_recipe).centerCrop().into(image)}
 private fun detail(){
  editing=false;selecting=false;selected.clear()
  val s=model!!;header(R.string.staples_title)
  root.addView(Ui.text(this,s.name,22f,true));root.addView(Ui.text(this,s.brand))
  s.ingredientId?.let{id->
   val row=Ui.row(this).apply{setPadding(0,dp(6),0,dp(6))}
   val label=Ui.text(this,getString(R.string.staple_link_value,"#${id}"),14f).apply{setTextColor(Ui.muted)}
   row.addView(label,LinearLayout.LayoutParams(0,-2,1f));root.addView(row)
   lifecycleScope.launch{
    try{val ingredient=Ui.data(api.getIngredient(id));if(model?.ingredientId==id)label.text=getString(R.string.staple_link_value,ingredient.name)}
    catch(e:CancellationException){throw e}catch(_:Exception){}
   }
  }
  s.images.forEach{photo(root,it)}
  if(s.notes.isNotBlank())root.addView(Ui.text(this,s.notes))
 }
 private fun editor(){
  editing=true;header(R.string.staple_edit);val s=model!!
  fun field(label:Int,value:String,multi:Boolean=false,change:(String)->Unit){val f=Ui.field(this,getString(label),value,multi);root.addView(f);f.doAfterTextChanged{change(it.toString());persist()}}
  field(R.string.receipt_name,s.name){model=model!!.copy(name=it)};field(R.string.staple_brand,s.brand){model=model!!.copy(brand=it)};field(R.string.staple_notes,s.notes,true){model=model!!.copy(notes=it)}
  val linkRow=Ui.row(this).apply{setPadding(0,dp(8),0,dp(4))}
  val linkLabel=Ui.text(this,getString(R.string.staple_link_none),14f,true).apply{setTextColor(Ui.muted)}
  linkRow.addView(linkLabel,LinearLayout.LayoutParams(0,-2,1f))
  linkRow.addView(Ui.pillButton(this,getString(R.string.staple_link_ingredient)){pickIngredient()},LinearLayout.LayoutParams(-2,-2).apply{marginEnd=dp(6)})
  if(s.ingredientId!=null)linkRow.addView(Ui.pillButton(this,getString(R.string.staple_link_clear)){
   model=model!!.copy(ingredientId=null);persist();editor()
  })
  root.addView(linkRow)
  s.ingredientId?.let{id->
   linkLabel.text=getString(R.string.staple_link_value,"#${id}")
   lifecycleScope.launch{
    try{val ingredient=Ui.data(api.getIngredient(id));if(model?.ingredientId==id)linkLabel.text=getString(R.string.staple_link_value,ingredient.name)}
    catch(e:CancellationException){throw e}catch(_:Exception){}
   }
  }
  s.images.forEachIndexed{i,url->photo(root,url);root.addView(Ui.button(this,getString(R.string.staple_remove_photo)){model=model!!.copy(images=model!!.images.filterIndexed{j,_->i!=j});persist();editor()})}
  if(s.images.size<6)root.addView(Ui.button(this,getString(R.string.staple_photos)){gallery.launch("image/*")})
  root.addView(Ui.button(this,getString(R.string.staple_save),true){if(model!!.name.isBlank()||model!!.images.isEmpty()){Toast.makeText(this,R.string.staple_required,Toast.LENGTH_SHORT).show();return@button};runTask{model=Ui.data(api.saveStaple(model!!));DraftWrites.clear(account,draftKey);detail()}})
 }

 private fun pickIngredient(){
  val search=Ui.field(this,getString(R.string.staple_link_search),"")
  val results=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
  val scroll=ScrollView(this).apply{addView(results,LinearLayout.LayoutParams(-1,-2))}
  val content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8));addView(search);addView(scroll,LinearLayout.LayoutParams(-1,dp(300)))}
  val dialog=AlertDialog.Builder(this).setTitle(R.string.staple_link_title).setView(content).setNegativeButton(android.R.string.cancel,null).create()
  var job:Job?=null
  fun searchNow(keyword:String){
   job?.cancel()
   job=lifecycleScope.launch{
    results.removeAllViews();results.addView(Ui.text(this@StaplesActivity,getString(R.string.loading),14f))
    try{
     val list=Ui.data(api.searchIngredients(keyword.trim())).take(20)
     results.removeAllViews()
     if(list.isEmpty()){results.addView(Ui.text(this@StaplesActivity,getString(R.string.staple_link_empty),14f).apply{setTextColor(Ui.muted)})}
     list.forEach{ingredient->
      val row=Ui.row(this@StaplesActivity).apply{
       setPadding(0,dp(9),0,dp(9));isClickable=true;isFocusable=true
       addView(Ui.text(this@StaplesActivity,ingredient.name,16f),LinearLayout.LayoutParams(0,-2,1f))
       ingredient.category?.takeIf{it.isNotBlank()}?.let{addView(Ui.text(this@StaplesActivity,it,12f).apply{setTextColor(Ui.muted)})}
       setOnClickListener{model=model?.copy(ingredientId=ingredient.id);persist();dialog.dismiss();editor()}
      }
      results.addView(row)
     }
    }catch(e:CancellationException){throw e}catch(e:Exception){
     results.removeAllViews();results.addView(Ui.text(this@StaplesActivity,Ui.errorMessage(this@StaplesActivity,e),13f).apply{setTextColor(Ui.muted)})
    }
   }
  }
  search.doAfterTextChanged{searchNow(it.toString())}
  dialog.setOnDismissListener{job?.cancel()}
  dialog.show()
  searchNow("")
 }
}
