package com.familyrecipes.android.ui.social

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ForegroundColorSpan
import android.text.style.URLSpan
import android.text.util.Linkify
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.signature.ObjectKey
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.data.model.*
import com.familyrecipes.android.ui.design.UserAvatar
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.meal.MealEditorActivity
import com.familyrecipes.android.ui.recipe.RecipeDetailActivity
import com.familyrecipes.android.util.MediaImages
import com.familyrecipes.android.util.ChatTime

class MessageAdapter(private val messages:List<Message>,private val currentUserId:Long,
    private val pendingAction:(Message)->Unit,private val translateAction:(Message)->Unit,
    private val recallAction:(Message)->Unit = {}):RecyclerView.Adapter<MessageAdapter.Holder>(){
    var members:List<GroupMember> = emptyList()
    var translating:Set<Long> = emptySet()
    class Holder(val root:LinearLayout):RecyclerView.ViewHolder(root)
    override fun onCreateViewHolder(parent:ViewGroup,type:Int)=Holder(Ui.box(parent.context,0).apply{layoutParams=RecyclerView.LayoutParams(-1,-2)})
    override fun getItemCount()=messages.size
    override fun onBindViewHolder(holder:Holder,position:Int){
        val message=messages[position];val c=holder.root.context
        fun dp(n:Int)=(c.resources.displayMetrics.density*n).toInt()
        val previous=messages.getOrNull(position-1)
        val timestamp=ChatTime.label(message.createdAt)
        val dateChanged=ChatTime.differentDay(previous?.createdAt,message.createdAt)
        val separate=position==0 || ChatTime.separate(previous?.createdAt,message.createdAt)
        val root=holder.root;root.removeAllViews();root.setPadding(dp(10),dp(if(separate)8 else 3),dp(10),dp(3))
        if(separate && timestamp.isNotEmpty())root.addView(Ui.text(c,ChatTime.label(message.createdAt,dateChanged || position==0),12f).apply{
            gravity=Gravity.CENTER;setTextColor(Ui.muted);setPadding(0,dp(8),0,dp(8))
        })
        if(message.messageType=="system"){
            root.addView(Ui.text(c,ChatSystemText.display(c,ChatContent.plain(message.content)),13f).apply{gravity=Gravity.CENTER;setTextColor(Ui.muted);setPadding(dp(24),dp(6),dp(24),dp(6))});return
        }
        val sent=message.senderId==currentUserId
        val sameSender=!separate && previous!=null && previous.senderId==message.senderId && previous.messageType!="system"
        val member=members.find{it.userId==message.senderId}
        val name=member?.nickname?.takeIf{it.isNotBlank()}?:message.sender?.username?:member?.user?.username?:
            (if(sent)PreferenceManager.userName else null)?:c.getString(R.string.chat_member_fallback,message.senderId?:0)
        if(message.isRecalled || (message.content.isEmpty() && message.messageType=="text")){
            val who=if(sent)c.getString(R.string.chat_you_recalled) else c.getString(R.string.chat_other_recalled,name)
            root.addView(Ui.text(c,who,13f).apply{gravity=Gravity.CENTER;setTextColor(Ui.muted);setPadding(dp(24),dp(6),dp(24),dp(6))})
            return
        }
        val row=Ui.row(c).apply{gravity=Gravity.TOP;layoutParams=LinearLayout.LayoutParams(-1,-2)}
        val avatar=if(sameSender)Space(c) else UserAvatar.create(c,name,message.sender?.avatar?:member?.user?.avatar)
        val senderId=message.senderId
        if(!sameSender && !sent && senderId!=null){
            avatar.isFocusable=true
            avatar.contentDescription=c.getString(R.string.shared_profile_title)
            avatar.setOnClickListener{
                c.startActivity(Intent(c,com.familyrecipes.android.ui.profile.UserProfileActivity::class.java)
                    .putExtra(com.familyrecipes.android.ui.profile.UserProfileActivity.EXTRA_USER_ID,senderId)
                    .putExtra(com.familyrecipes.android.ui.profile.UserProfileActivity.EXTRA_USERNAME,name)
                    .putExtra(com.familyrecipes.android.ui.profile.UserProfileActivity.EXTRA_AVATAR,message.sender?.avatar?:member?.user?.avatar))
            }
        }
        val column=Ui.box(c,0).apply{setBackgroundColor(Color.TRANSPARENT);gravity=if(sent)Gravity.END else Gravity.START}
        if(!sameSender && !sent)column.addView(Ui.text(c,name,13f).apply{setTextColor(Ui.muted);setPadding(dp(2),0,0,dp(4));maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
        val bubble=ChatBubbleLayout(c).apply{
            setPadding(dp(12),dp(10),dp(12),dp(10))
            background=GradientDrawable().apply{setColor(if(sent)Ui.blue else Ui.surface);cornerRadius=dp(20).toFloat();if(!sent)setStroke(dp(1),c.getColor(R.color.outline))}
        }
        val foreground=if(sent)Ui.onBlue else Ui.ink
        val link=ChatContent.link(message.content)
        if(message.messageType=="sticker"){
            bubble.setPadding(dp(2),dp(2),dp(2),dp(2))
            bubble.background=GradientDrawable().apply{
                setColor(Ui.surface)
                cornerRadius=dp(14).toFloat()
                setStroke(dp(1),c.getColor(R.color.outline))
            }
            val image=ImageView(c).apply{
                contentDescription=c.getString(R.string.chat_sticker)
                adjustViewBounds=true
                maxWidth=dp(188)
                maxHeight=dp(220)
                minimumWidth=dp(72)
                minimumHeight=dp(72)
                scaleType=ImageView.ScaleType.FIT_CENTER
                background=GradientDrawable().apply{cornerRadius=dp(12).toFloat();setColor(Ui.surfaceAlt)}
                clipToOutline=true
                setOnClickListener{showFullChatImage(c, message.content, currentUserId)}
            }
            bubble.addView(image,LinearLayout.LayoutParams(-2,-2))
            Glide.with(image).load(MediaImages.model(message.content)).signature(ObjectKey(currentUserId)).into(image)
        }else if(link!=null){
            val trimmedContent=message.content.trimStart()
            val prep=trimmedContent.startsWith("备菜") || trimmedContent.startsWith("Prep",ignoreCase=true)
            val kind=when(link.kind){
                "staple" -> R.string.staples_title
                "memo" -> R.string.chat_memo_title
                "meal" -> R.string.menu_title
                "recipe" -> R.string.chat_recipe
                else -> if(prep)R.string.chat_prep else R.string.chat_order
            }
            val icon=when(link.kind){
                "recipe" -> R.drawable.ic_book_outline
                "memo" -> R.drawable.ic_tag_note
                else -> if(prep)R.drawable.ic_ui_prep else R.drawable.ic_ui_order
            }
            val accent=if(link.kind=="recipe")Ui.blue else if(link.kind=="memo")Ui.primaryDark else c.getColor(if(prep)R.color.message_group_icon else R.color.message_reminder_icon)
            val tint=if(link.kind=="recipe" || link.kind=="memo")Ui.pale else c.getColor(if(prep)R.color.message_group_bg else R.color.message_reminder_bg)
            bubble.setPadding(dp(10),dp(8),dp(10),dp(8))
            bubble.background=GradientDrawable().apply{setColor(Ui.surface);cornerRadius=dp(14).toFloat();setStroke(dp(1),c.getColor(R.color.outline))}

            // 紧凑顶部标签行：[小图标 + 类型] ─────────────── ›
            val topBar=Ui.row(c)
            val tagPill=Ui.row(c).apply{
                setPadding(dp(6),dp(2),dp(7),dp(2))
                background=GradientDrawable().apply{setColor(tint);cornerRadius=dp(6).toFloat()}
            }
            tagPill.addView(ImageView(c).apply{setImageResource(icon);imageTintList=ColorStateList.valueOf(accent);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(13),dp(13)).apply{marginEnd=dp(4)})
            tagPill.addView(Ui.text(c,c.getString(kind),10.5f,true).apply{setTextColor(accent);setPadding(0,0,0,0)})
            topBar.addView(tagPill,LinearLayout.LayoutParams(-2,-2))
            topBar.addView(View(c),LinearLayout.LayoutParams(0,1,1f))
            topBar.addView(Ui.text(c,"›",15f,true).apply{setTextColor(accent);setPadding(dp(4),0,0,0)})
            bubble.addView(topBar,LinearLayout.LayoutParams(-1,-2))

            val lines=message.content.replace(ChatContent.linkPattern,"").trim().lines().filter{it.isNotBlank()}
            val nonUrlLines=lines.filterNot{line->
                (line.startsWith("https://")||line.startsWith("http://")) &&
                    (line.contains("/api/upload/") || line.matches(Regex("(?i).*\\.(png|jpg|jpeg|webp|gif)(\\?.*)?$")))
            }
            val title=nonUrlLines.firstOrNull().orEmpty()
                .replace(Regex("^(菜谱|点菜|备菜|安排菜单|公告板|Recipe|Order|Prep|Menu|Board)[：:]\\s*",RegexOption.IGNORE_CASE),"")
                .ifBlank{c.getString(kind)}

            val bodyRow=Ui.row(c).apply{setPadding(0,dp(5),0,0);gravity=Gravity.CENTER_VERTICAL}
            val textCol=Ui.box(c,0).apply{setBackgroundColor(Color.TRANSPARENT)}
            textCol.addView(Ui.text(c,title,14.5f,true).apply{
                maxLines=2
                ellipsize=android.text.TextUtils.TruncateAt.END
                setPadding(0,0,0,0)
            })
            val summary=nonUrlLines.drop(1).joinToString(" · ").trim()
            if(summary.isNotEmpty()){
                textCol.addView(Ui.text(c,summary,12f).apply{
                    setTextColor(Ui.muted)
                    maxLines=2
                    ellipsize=android.text.TextUtils.TruncateAt.END
                    setPadding(0,dp(2),0,0)
                })
            }
            bodyRow.addView(textCol,LinearLayout.LayoutParams(0,-2,1f))

            if(link.kind=="staple"){
                val url=lines.firstOrNull{line->
                    (line.startsWith("https://")||line.startsWith("http://")) &&
                        (line.contains("/api/upload/") || line.matches(Regex("(?i).*\\.(png|jpg|jpeg|webp|gif)(\\?.*)?$")))
                }
                if(!url.isNullOrBlank()){
                    val thumb=ImageView(c).apply{
                        contentDescription=title
                        scaleType=ImageView.ScaleType.CENTER_CROP
                        background=GradientDrawable().apply{cornerRadius=dp(8).toFloat();setColor(Ui.pale)}
                        clipToOutline=true
                    }
                    bodyRow.addView(thumb,LinearLayout.LayoutParams(dp(42),dp(42)).apply{marginStart=dp(8)})
                    Glide.with(thumb).load(MediaImages.model(url)).signature(ObjectKey(currentUserId)).centerCrop().into(thumb)
                }
            }
            bubble.addView(bodyRow,LinearLayout.LayoutParams(-1,-2))

            bubble.isFocusable=true
            bubble.setOnClickListener{
                if(message.id==null)pendingAction(message)
                else if(link.kind=="staple")c.startActivity(Intent(c,com.familyrecipes.android.ui.fridge.StaplesActivity::class.java).putExtra("staple_id",link.id))
                else if(link.kind=="memo")c.startActivity(Intent(c,com.familyrecipes.android.ui.MainActivity::class.java).putExtra("navigate_to","meals").putExtra("kitchen_id",link.id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                else if(link.kind=="meal")c.startActivity(Intent(c,MealEditorActivity::class.java).putExtra("meal_id",link.id))
                else c.startActivity(Intent(c,RecipeDetailActivity::class.java).putExtra("recipe_id",link.id))
            }
        }else{
            val styled=ChatMentions.decode(message.content)
            styled.getSpans(0,styled.length,MentionSpan::class.java).forEach{span->styled.setSpan(ForegroundColorSpan(if(sent)Ui.onBlue else Ui.blue),styled.getSpanStart(span),styled.getSpanEnd(span),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)}
            val text=Ui.text(c,"",17f).apply{setPadding(0,0,0,0);setTextColor(foreground);setLinkTextColor(if(sent)Ui.onBlue else Ui.blue);setLineSpacing(dp(3).toFloat(),1f);this.text=styled}
            Linkify.addLinks(text,Linkify.WEB_URLS)
            text.setTextIsSelectable(true)
            text.isLongClickable=true
            // LinkMovementMethod would swallow the long-press needed for system text selection.
            if(styled.getSpans(0,styled.length,URLSpan::class.java).isNotEmpty())text.movementMethod=LinkMovementMethod.getInstance()
            bubble.addView(text)
        }
        val translationText=message.translation?.takeIf{it.status=="ready" && it.language==com.familyrecipes.android.data.remote.ApiClient.contentLanguage()}?.text?.takeIf{it.isNotBlank()}
        translationText?.let{translation->
            val block=Ui.text(c,"",14f).apply{
                text=ChatMentions.decode(translation)
                setTextColor(if(sent)Ui.onBlue else Ui.ink)
                setPadding(dp(9),dp(7),dp(9),dp(7))
                background=with(Ui){c.paperCard(if(sent)0x33FFFFFF else Ui.pale,12,if(sent)null else Ui.outline)}
            }
            bubble.addView(block,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
        }
        val cardMaxW = minOf(dp(236), (c.resources.displayMetrics.widthPixels * 0.68f).toInt())
        column.addView(bubble,LinearLayout.LayoutParams(if(link!=null) cardMaxW else -2,-2))
        // 自己的消息在 2 分钟内可以撤回（与微信一致，不区分群类型）
        if(sent && message.id!=null && message.messageType!="system"){
            val age=ChatTime.instant(message.createdAt)?.let{java.time.Duration.between(it,java.time.Instant.now()).seconds}
            if(age!=null && age in 0..120){
                column.addView(Ui.row(c).apply{
                    gravity=Gravity.END;setPadding(0,dp(2),dp(4),0)
                    addView(Ui.pillButton(c,c.getString(R.string.chat_recall)){recallAction(message)}.apply{
                        textSize=11f;minHeight=dp(26);minimumHeight=dp(26);setPadding(dp(8),dp(1),dp(8),dp(1))
                    },LinearLayout.LayoutParams(-2,-2))
                },LinearLayout.LayoutParams(-1,-2))
            }
        }
        val plain=ChatContent.plain(message.content)
        val translatable=message.id!=null && !sent && message.messageType=="text" && link==null &&
            plain.isNotBlank() && needsTranslation(plain)
        if(translatable && translationText==null){
            val busy=message.id in translating
            val button=Ui.pillButton(c,c.getString(if(busy)R.string.chat_translating else R.string.chat_translate)){
                if(!busy)translateAction(message)
            }.apply{
                isEnabled=!busy;alpha=if(busy)0.6f else 1f
                textSize=11f;minHeight=dp(26);minimumHeight=dp(26)
                setPadding(dp(8),dp(1),dp(8),dp(1))
            }
            column.addView(Ui.row(c).apply{
                gravity=if(sent)Gravity.END else Gravity.START
                setPadding(0,dp(2),0,0)
                addView(button,LinearLayout.LayoutParams(-2,-2))
            },LinearLayout.LayoutParams(-1,-2))
        }
        if(ChatContent.mentions(message.content,currentUserId) && !sent)column.addView(Ui.text(c,c.getString(R.string.chat_mentioned),13f,true).apply{setTextColor(Ui.blue);setPadding(0,dp(4),0,0)})
        if(message.id==null){
            column.addView(Ui.text(c,(if(message.localError==null)"◷ " else "❗ ")+c.getString(if(message.localError==null)R.string.chat_pending else R.string.chat_retry),13f).apply{
                setTextColor(Ui.muted);minimumHeight=dp(40);setPadding(0,dp(4),0,0);setOnClickListener{pendingAction(message)}
            })
        }
        if(!sent)row.addView(avatar,LinearLayout.LayoutParams(dp(36),dp(36)))
        // Reserve the avatar first; content receives only the remaining real viewport width.
        row.addView(column,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(7);marginEnd=dp(7)})
        if(sent)row.addView(avatar,LinearLayout.LayoutParams(dp(36),dp(36)))
        root.addView(row)
    }

    /** Only offer translation when the text is not already in the reader's language. */
    private fun needsTranslation(text:String):Boolean{
        val hasCjk=text.any{it.code in 0x4E00..0x9FFF}
        val hasLatin=text.any{it in 'a'..'z' || it in 'A'..'Z'}
        return if(ApiClient.contentLanguage()=="en")hasCjk else hasLatin && !hasCjk
    }

    private fun showFullChatImage(c: Context, url: String, userId: Long) {
        val d = c.resources.displayMetrics.density
        fun px(n: Int) = (n * d).toInt()
        val dialog = android.app.Dialog(c, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(c).apply {
            setBackgroundColor(0xEE000000.toInt())
            setOnClickListener { dialog.dismiss() }
        }
        val iv = ImageView(c).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener { dialog.dismiss() }
        }
        Glide.with(c).load(MediaImages.model(url)).signature(ObjectKey(userId)).into(iv)
        root.addView(iv, FrameLayout.LayoutParams(-1, -1).apply {
            setMargins(px(12), px(24), px(12), px(24))
        })
        val close = TextView(c).apply {
            text = "✕"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0x66000000)
                cornerRadius = px(18).toFloat()
            }
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(close, FrameLayout.LayoutParams(px(36), px(36)).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(px(16), px(20), px(16), px(16))
        })
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dialog.setContentView(root, ViewGroup.LayoutParams(-1, -1))
        dialog.show()
    }
}
