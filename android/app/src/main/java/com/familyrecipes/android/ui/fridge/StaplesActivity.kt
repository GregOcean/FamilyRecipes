package com.familyrecipes.android.ui.fridge
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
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
 private fun header(title:Int){root.removeAllViews();root.addView(Ui.row(this).apply{addView(Ui.back(this@StaplesActivity){finish()});addView(Ui.text(this@StaplesActivity,getString(title),21f,true))})}
 private fun runTask(block:suspend ()->Unit){if(busy)return;busy=true;lifecycleScope.launch{try{block()}catch(e:CancellationException){throw e}catch(e:Exception){Ui.toast(this@StaplesActivity,e);if(root.childCount==0)root.addView(Ui.button(this@StaplesActivity,getString(R.string.social_retry)){recreate()})}finally{busy=false}}}
 private suspend fun listing(){editing=false;header(R.string.staples_title);root.addView(Ui.button(this,getString(R.string.staple_new),true){runTask{draftKey="staple:$kitchen:0";model=LocalStore.instance.records().get(account,"draft",draftKey)?.let{Gson().fromJson(it,KitchenStaple::class.java)}?:KitchenStaple(kitchenId=kitchen);editor()}});val rows=Ui.data(api.staples(requireNotNull(kitchen)));if(rows.isEmpty())root.addView(Ui.text(this,getString(R.string.staple_empty)));rows.forEach{s->
  val card=Ui.card(this);val row=Ui.row(this)
  val thumb=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP;contentDescription=s.name;setBackgroundColor(getColor(R.color.primary_light))}
  val size=(92*resources.displayMetrics.density).toInt();row.addView(thumb,LinearLayout.LayoutParams(size,size))
  Glide.with(this).load(MediaImages.model(s.images.firstOrNull())).placeholder(R.drawable.placeholder_recipe).error(R.drawable.placeholder_recipe).centerCrop().into(thumb)
  val text=Ui.box(this,4);text.addView(Ui.text(this,s.name,17f,true));if(s.brand.isNotBlank())text.addView(Ui.text(this,s.brand,14f));text.addView(Ui.text(this,resources.getQuantityString(R.plurals.staple_photo_count,s.images.size,s.images.size),13f).apply{setTextColor(Ui.muted)})
  row.addView(text,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=(14*resources.displayMetrics.density).toInt()})
  card.addView(row);card.setOnClickListener{model=s;detail()};root.addView(card)
}}
 private fun photo(parent:LinearLayout,url:String?){if(url==null)return;val image=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP;contentDescription=model?.name};parent.addView(image,LinearLayout.LayoutParams(-1,(160*resources.displayMetrics.density).toInt()));Glide.with(this).load(MediaImages.model(url)).placeholder(R.drawable.placeholder_recipe).error(R.drawable.placeholder_recipe).centerCrop().into(image)}
 private fun detail(){editing=false;val s=model!!;header(R.string.staples_title);root.addView(Ui.text(this,s.name,22f,true));root.addView(Ui.text(this,s.brand));s.images.forEach{photo(root,it)};root.addView(Ui.text(this,s.notes));
  root.addView(
   Ui.button(this,getString(R.string.staple_stock),true){startActivity(Intent(this,AddIngredientActivity::class.java).putExtra("staple_id",s.id))},
   LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=(10*resources.displayMetrics.density).toInt()})
  actionRow(
   Ui.button(this,getString(R.string.staple_share_external)){shareExternal(s)},
   Ui.button(this,getString(R.string.staple_share)){chooseGroup(s)})
  if(s.editable){
   val edit=Ui.button(this,getString(R.string.staple_edit)){draftKey="staple:${s.kitchenId}:${s.id}";editor()}
   val delete=Ui.button(this,getString(R.string.staple_delete)){
    AlertDialog.Builder(this).setMessage(R.string.staple_delete_confirm).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok){_,_->runTask{Ui.data(api.deleteStaple(s.id!!));listing()}}.show()
   }.apply{setTextColor(android.graphics.Color.rgb(179, 38, 30))}
   actionRow(edit,delete)
  } else {
   root.addView(
    Ui.button(this,getString(R.string.staple_copy),true){runTask{model=Ui.data(api.copyStaple(s.id!!,requireNotNull(kitchen)));detail()}},
    LinearLayout.LayoutParams(-1,-2).apply{topMargin=(8*resources.displayMetrics.density).toInt()})
  }
 }
 private fun actionRow(vararg buttons:View){
  val row=Ui.row(this)
  buttons.forEachIndexed{i,v->row.addView(v,LinearLayout.LayoutParams(0,-2,1f).apply{if(i>0)marginStart=(6*resources.displayMetrics.density).toInt()})}
  root.addView(row,LinearLayout.LayoutParams(-1,-2).apply{topMargin=(8*resources.displayMetrics.density).toInt()})
 }
 private fun chooseGroup(s:KitchenStaple){runTask{
  val groups=Ui.data(api.getGroupsList())
  if(groups.isEmpty()){Toast.makeText(this@StaplesActivity,R.string.staple_no_group,Toast.LENGTH_SHORT).show();return@runTask}
  AlertDialog.Builder(this@StaplesActivity).setTitle(R.string.staple_share).setItems(groups.map{it.name}.toTypedArray()){_,i->
   runTask{Ui.data(api.shareStaple(s.id!!,ChatShareRequest(groups[i].id!!,java.util.UUID.randomUUID().toString())));Toast.makeText(this@StaplesActivity,R.string.ui_54bba45c94,Toast.LENGTH_SHORT).show()}
  }.show()
 }}
 private fun shareExternal(s:KitchenStaple){runTask{
  val text=buildList{add(s.name);if(s.brand.isNotBlank())add(s.brand);if(s.notes.isNotBlank())add(s.notes)}.joinToString("\n")
  val image=s.images.firstOrNull()
  var file:File?=null
  if(image!=null)withContext(Dispatchers.IO){
   file=runCatching{
    val target=File(cacheDir,"staple-${s.id}.jpg")
    if(!target.exists()||target.length()==0L){
     val downloaded=Glide.with(this@StaplesActivity).asFile().load(MediaImages.model(image)).submit().get()
     if(downloaded.absolutePath!=target.absolutePath)downloaded.copyTo(target,overwrite=true)
    }
    target
   }.getOrNull()
  }
  val uri=file?.takeIf{it.exists()&&it.length()>0}?.let{FileProvider.getUriForFile(this@StaplesActivity,"$packageName.fileprovider",it)}
  val send=if(uri!=null)Intent(Intent.ACTION_SEND).apply{
   type="image/*";putExtra(Intent.EXTRA_STREAM,uri);putExtra(Intent.EXTRA_TEXT,text);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
   clipData=android.content.ClipData.newRawUri("staple",uri)
  }else Intent(Intent.ACTION_SEND).apply{type="text/plain";putExtra(Intent.EXTRA_TEXT,text)}
  startActivity(Intent.createChooser(send,getString(R.string.staple_share_external)))
 }}
 private fun editor(){editing=true;header(R.string.staple_edit);val s=model!!
  fun field(label:Int,value:String,multi:Boolean=false,change:(String)->Unit){val f=Ui.field(this,getString(label),value,multi);root.addView(f);f.doAfterTextChanged{change(it.toString());persist()}}
  field(R.string.receipt_name,s.name){model=model!!.copy(name=it)};field(R.string.staple_brand,s.brand){model=model!!.copy(brand=it)};field(R.string.staple_notes,s.notes,true){model=model!!.copy(notes=it)}
  s.images.forEachIndexed{i,url->photo(root,url);root.addView(Ui.button(this,getString(R.string.staple_remove_photo)){model=model!!.copy(images=model!!.images.filterIndexed{j,_->i!=j});persist();editor()})}
  if(s.images.size<6)root.addView(Ui.button(this,getString(R.string.staple_photos)){gallery.launch("image/*")})
  root.addView(Ui.button(this,getString(R.string.staple_save),true){if(model!!.name.isBlank()||model!!.images.isEmpty()){Toast.makeText(this,R.string.staple_required,Toast.LENGTH_SHORT).show();return@button};runTask{model=Ui.data(api.saveStaple(model!!));DraftWrites.clear(account,draftKey);detail()}})
 }
}
