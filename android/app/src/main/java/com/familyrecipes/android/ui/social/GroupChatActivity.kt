package com.familyrecipes.android.ui.social

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Spanned
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.familyrecipes.android.R
import com.familyrecipes.android.data.local.*
import com.familyrecipes.android.data.model.*
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.databinding.ActivityGroupChatBinding
import com.familyrecipes.android.ui.design.Ui
import com.familyrecipes.android.ui.design.UiStrings
import com.familyrecipes.android.ui.recipe.RecipePickerActivity
import com.familyrecipes.android.websocket.WebSocketManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.gson.Gson
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody

/** Durable REST delivery; WebSocket only wakes the cursor-based receiver. */
class GroupChatActivity : AppCompatActivity() {
    private lateinit var binding: ActivityGroupChatBinding
    private var searchTargetLocated = false
    private val messages = mutableListOf<Message>()
    private lateinit var adapter: MessageAdapter
    private var members = emptyList<GroupMember>()
    private var groupId = 0L
    private val account = LocalStore.account
    private val userId = PreferenceManager.userId
    private val json = Gson()
    private var restoring = true
    private var draftRevision = 0
    private var choosingMembers = false
    private var syncJob: Job? = null
    private var syncPending = false
    private var pendingCameraFile: java.io.File? = null
    private val translatingIds=mutableSetOf<Long>()
    private var readJob:Job?=null
    private val window=MutableStateFlow(100)
    private val beforeWindow=MutableStateFlow(Long.MAX_VALUE)
    private var loadingOlder=false
    private var historyEnd=false
    private var blockedStatus:Int?=null
    private val ws by lazy { WebSocketManager.getInstance() }
    companion object {
        const val EXTRA_GROUP_ID = "group_id"
        const val EXTRA_GROUP_NAME = "group_name"
        const val EXTRA_MEMBER_COUNT = "member_count"
        var visibleGroup: Long? = null
    }
    private fun s(id: Int) = getString(id)
    private val recipePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if(result.resultCode == Activity.RESULT_OK) {
            val dishes = runCatching { json.fromJson(result.data?.getStringExtra("dishes"), Array<MealDish>::class.java).orEmpty().toList() }.getOrDefault(emptyList())
            if(dishes.isNotEmpty()) confirmShare(dishes.joinToString("、") { it.name }) {
                dishes.forEach { dish -> dish.recipeId?.let { id ->
                    ChatRepository.enqueue(account, groupId, "菜谱：${dish.name}\nfamilyrecipes://recipe/$id", "recipe_share", id)
                } }
            }
        }
    }
    private fun uploadAndSendChatImage(uri: android.net.Uri, cleanupFile: java.io.File? = null) {
        lifecycleScope.launch {
            var compressed: java.io.File? = null
            try {
                compressed = com.familyrecipes.android.util.InventoryImages.copyCompressed(
                    this@GroupChatActivity, uri, maxEdge = 1280, quality = 82
                )
                val body = okhttp3.MultipartBody.Part.createFormData(
                    "file", compressed.name, compressed.asRequestBody("image/jpeg".toMediaType())
                )
                val url = Ui.data(ApiClient.getAccountService(account).uploadImage(body, "sticker"))
                ChatRepository.enqueue(account, groupId, url, "sticker")
                requestSync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Ui.toast(this@GroupChatActivity, e)
            } finally {
                compressed?.delete()
                cleanupFile?.delete()
            }
        }
    }

    private val stickerPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) uploadAndSendChatImage(uri)
    }

    private val cameraCapture = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingCameraFile
        pendingCameraFile = null
        if (ok && f != null && f.exists()) {
            uploadAndSendChatImage(android.net.Uri.fromFile(f), cleanupFile = f)
        } else {
            f?.delete()
        }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if(!PreferenceManager.isLoggedIn() || intent.getStringExtra("notification_account")?.let{it!=account}==true){
            toast(s(R.string.social_account_changed));finish();return
        }
        binding = ActivityGroupChatBinding.inflate(layoutInflater); setContentView(binding.root)
        groupId = intent.getLongExtra(EXTRA_GROUP_ID, 0)
        val searchTarget=intent.getLongExtra("message_id",0)
        if(searchTarget>0){beforeWindow.value=if(searchTarget==Long.MAX_VALUE)searchTarget else searchTarget+1
            lifecycleScope.launch{try{ChatRepository.loadOlder(account,groupId,beforeWindow.value)}catch(e:CancellationException){throw e}catch(_:Exception){}}
        }
        if(groupId <= 0) { finish(); return }
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.tvGroupName.text = intent.getStringExtra(EXTRA_GROUP_NAME)
        fun manage(){startActivity(Intent(this,com.familyrecipes.android.ui.settings.GroupSettingsActivity::class.java).putExtra("group_id",groupId))}
        binding.btnMembers.setOnClickListener { manage() }
        binding.tvGroupName.setOnClickListener { manage() }
        binding.btnSticker.setOnClickListener { showEmoji() }
        binding.etMessage.setOnTouchListener { _, event ->
            if(event.action == android.view.MotionEvent.ACTION_DOWN) hideEmoji()
            false
        }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if(binding.emojiPanel.visibility == View.VISIBLE) hideEmoji() else finish()
            }
        })
        binding.btnShare.setOnClickListener { showShare() }
        binding.tvSync.setOnClickListener {
            when(blockedStatus){401->{startActivity(Intent(this,com.familyrecipes.android.ui.MainActivity::class.java).putExtra("navigate_to","profile").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));finish()};403,404->finish();else->requestSync()}
        }
        binding.btnNewMessages.setOnClickListener{
            if(beforeWindow.value!=Long.MAX_VALUE){beforeWindow.value=Long.MAX_VALUE;window.value=100;searchTargetLocated=true}
            if(messages.isNotEmpty())binding.rvMessages.smoothScrollToPosition(messages.lastIndex)
        }
        adapter = MessageAdapter(messages, userId, ::pendingAction, ::translateMessage, ::recallMessage)
        binding.rvMessages.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        binding.rvMessages.adapter = adapter
        binding.rvMessages.addOnScrollListener(object:androidx.recyclerview.widget.RecyclerView.OnScrollListener(){
            override fun onScrolled(view:androidx.recyclerview.widget.RecyclerView,dx:Int,dy:Int){
                markVisibleRead()
                val layout=view.layoutManager as LinearLayoutManager
                if(dy<0 && layout.findFirstVisibleItemPosition()<3)loadOlder()
                if(!view.canScrollVertically(1))binding.btnNewMessages.visibility=if(beforeWindow.value==Long.MAX_VALUE)View.GONE else View.VISIBLE
            }
        })
        lifecycleScope.launch { loadMembers() }
        val dao = LocalStore.instance.records()
        lifecycleScope.launch {
            val revision = draftRevision
            val draft = dao.get(account, "draft", "chat:$groupId")
            if(revision == draftRevision) {
                binding.etMessage.setText(ChatMentions.decode(draft.orEmpty()))
                binding.etMessage.setSelection(binding.etMessage.length())
            }
            restoring = false
        }
        binding.etMessage.doAfterTextChanged { text ->
            draftRevision++
            if(!restoring) {
                DraftWrites.put(account, "chat:$groupId", ChatMentions.encode(text ?: ""))
                val cursor = binding.etMessage.selectionStart
                if(cursor > 0 && text?.getOrNull(cursor - 1) in listOf('@', '＠') && !choosingMembers)
                    showMembers(true, cursor - 1)
            }
        }
        binding.btnSend.setOnClickListener {
            val content = ChatMentions.encode(binding.etMessage.text).trim()
            if(content.isBlank()) return@setOnClickListener
            if(content.length > 4000) { toast(s(R.string.chat_length)); return@setOnClickListener }
            binding.btnSend.isEnabled = false
            lifecycleScope.launch {
                try {
                    DraftWrites.flush()
                    ChatRepository.enqueue(account, groupId, content)
                    if(ChatMentions.encode(binding.etMessage.text).trim() == content) binding.etMessage.setText("")
                    requestSync()
                } catch(e: CancellationException) { throw e }
                  catch(e: Exception) { Ui.toast(this@GroupChatActivity, e) }
                finally { binding.btnSend.isEnabled = true }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(combine(window,beforeWindow){limit,before->limit to before}.flatMapLatest{(limit,before)->dao.observeBefore(account,"chat:$groupId",before,limit)}, dao.observe(account, "outbox")) { rows, pending ->
                        rows.map { json.fromJson(it.json, Message::class.java) }.sortedBy { it.id } to
                            pending.map { json.fromJson(it.json, PendingMessage::class.java) }.filter { it.groupId == groupId }.sortedBy{it.sequence}
                    }.collect { (history, pending) ->
                        val layout=binding.rvMessages.layoutManager as LinearLayoutManager
                        val first=layout.findFirstVisibleItemPosition()
                        val anchorId=messages.getOrNull(first)?.id
                        val anchorTop=layout.findViewByPosition(first)?.top ?: 0
                        val atBottom = !binding.rvMessages.canScrollVertically(1)
                        val previousTail=messages.lastOrNull()?.let { it.clientMessageId ?: it.id?.toString() }
                        val knownIds = history.mapNotNull { it.clientMessageId }.toSet()
                        messages.clear(); messages.addAll(history)
                        pending.filter { it.clientId !in knownIds }.forEach { item ->
                            messages.add(Message(id=null, groupId=groupId, senderId=userId,
                                content=item.content, messageType=if(item.type == "sticker") "sticker" else "text",
                                createdAt=null, sender=null, clientMessageId=item.clientId, localError=when(item.state){"auth"->s(R.string.social_login_expired);"unavailable"->s(R.string.social_group_unavailable);"retrying"->s(R.string.social_retry_later);else->item.error}))
                        }
                        adapter.notifyDataSetChanged()
                        val tail=messages.lastOrNull()
                        val sentNew=tail?.senderId==userId && (tail.clientMessageId ?: tail.id?.toString())!=previousTail
                        val target=intent.getLongExtra("message_id",0L)
                        val targetIndex=messages.indexOfFirst { it.id==target }
                        if(!searchTargetLocated && target>0 && targetIndex>=0) {
                            binding.rvMessages.scrollToPosition(targetIndex)
                            searchTargetLocated=true
                        } else if(!atBottom && anchorId!=null && !sentNew) {
                            val anchorIndex=messages.indexOfFirst { it.id==anchorId }
                            if(anchorIndex>=0) layout.scrollToPositionWithOffset(anchorIndex,anchorTop)
                        } else if((atBottom || sentNew) && messages.isNotEmpty()) binding.rvMessages.scrollToPosition(messages.lastIndex)
                        if(!atBottom && !sentNew && tail?.senderId!=userId && (tail?.clientMessageId?:tail?.id?.toString())!=previousTail)
                            binding.btnNewMessages.visibility=View.VISIBLE
                        binding.rvMessages.post{markVisibleRead()}
                    }
                }
                launch { while(true) { requestSync(); delay(10000) } }
                launch {
                    ws.messageFlow.collect { incoming ->
                        if (incoming.groupId == groupId) {
                            val needsCatchUp = if (incoming.id != null) {
                                runCatching { ChatRepository.saveServerMessage(account, groupId, incoming) }.getOrDefault(true)
                            } else true
                            if (needsCatchUp) requestSync()
                        }
                    }
                }
            }
        }
    }
    override fun onStart() { super.onStart();if(!::binding.isInitialized)return
        if(account!=LocalStore.account || !PreferenceManager.isLoggedIn()){finish();return}
        visibleGroup=groupId;ChatNotifications.clearGroup(account,groupId);ws.connect(groupId,userId)
    }
    override fun onStop() {
        readJob?.cancel()
        if(visibleGroup==groupId){visibleGroup=null;ws.disconnect()}
        super.onStop()
    }
    private fun requestSync() {
        if (blockedStatus != null) return
        if (syncJob?.isActive == true) {
            syncPending = true
            return
        }
        syncJob = lifecycleScope.launch {
            try {
                do {
                    syncPending = false
                    ChatRepository.sync(account, groupId)
                } while (syncPending && blockedStatus == null)
                binding.tvSync.visibility = View.GONE
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) ws.connect(groupId, userId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                blockedStatus = (e as? ChatSyncException)?.status?.takeIf { it in listOf(401, 403, 404) }
                binding.tvSync.text = s(when (blockedStatus) {
                    401 -> R.string.social_login_expired
                    403, 404 -> R.string.social_group_unavailable
                    else -> R.string.chat_offline
                })
                binding.tvSync.visibility = View.VISIBLE
                if (blockedStatus != null) binding.btnSend.isEnabled = false
                android.util.Log.w("GroupChat", "Sync failed: ${e.javaClass.simpleName}")
            }
        }
    }
    private fun markVisibleRead(){
        if(!::binding.isInitialized || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || account!=LocalStore.account)return
        val layout=binding.rvMessages.layoutManager as LinearLayoutManager
        val last=layout.findLastVisibleItemPosition()
        if(last<0)return
        val id=messages.take(last+1).mapNotNull{it.id}.maxOrNull()?:return
        readJob?.cancel();readJob=lifecycleScope.launch{
            delay(300)
            if(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return@launch
            try{ChatRepository.markRead(account,groupId,id)}catch(e:CancellationException){throw e}catch(_:Exception){}
        }
    }
    private fun loadOlder(){
        if(loadingOlder || historyEnd || messages.isEmpty())return
        val oldest=messages.mapNotNull{it.id}.minOrNull()?:return
        loadingOlder=true
        // Reveal already cached pages even if the following network fetch is offline.
        window.value+=50
        lifecycleScope.launch{try{
            val count=ChatRepository.loadOlder(account,groupId,oldest)
            historyEnd=count<50
        }catch(e:CancellationException){throw e}catch(e:Exception){Ui.toast(this@GroupChatActivity,e)}finally{loadingOlder=false}}
    }
    private suspend fun loadMembers(): Boolean {
        GroupCache.detail(account,groupId)?.let { cached ->
            members=cached.members.orEmpty()
            adapter.members=members
            adapter.notifyDataSetChanged()
        }
        return try {
            val group = Ui.data(ApiClient.getAccountService(account).getGroupDetail(groupId))
            if(account!=LocalStore.account) return false
            GroupCache.saveDetail(account,group)
            members = group.members.orEmpty()
            // 个人空间只属于自己：不展示成员入口，避免出现“加人”的可能
            binding.btnMembers.visibility = if(group.personal) View.GONE else View.VISIBLE
            binding.tvGroupName.text = if(group.personal) getString(R.string.chat_personal_space_name)
                else resources.getQuantityString(R.plurals.social_chat_group_count,members.size,group.name,members.size)
            adapter.members = members
            adapter.notifyDataSetChanged()
            true
        } catch(e: CancellationException) { throw e }
          catch(_: Exception) { members.isNotEmpty() }
    }
    private fun sheet(title: String = ""): Pair<BottomSheetDialog, LinearLayout> {
        val dialog = BottomSheetDialog(this)
        val root = Ui.box(this)
        if (title.isNotBlank()) root.addView(Ui.text(this, title, 22f, true))
        dialog.setContentView(Ui.scroll(this, root))
        dialog.show()
        return dialog to root
    }
    private fun showMembers(mention: Boolean, typedAt: Int? = null) {
        if(choosingMembers) return
        choosingMembers = true
        val (dialog, root) = sheet(s(if(mention) R.string.chat_mention else R.string.chat_members))
        dialog.setOnDismissListener { choosingMembers = false }
        val body = Ui.box(this, 0); root.addView(body)
        fun load() { lifecycleScope.launch {
            body.removeAllViews(); body.addView(Ui.text(this@GroupChatActivity, s(R.string.chat_loading)))
            val success = loadMembers()
            if(!dialog.isShowing) return@launch
            body.removeAllViews()
            if(!success) {
                body.addView(Ui.button(this@GroupChatActivity, s(R.string.chat_failed_load)) { load() }); return@launch
            }
            if(!mention)body.addView(Ui.button(this@GroupChatActivity,getString(R.string.group_manage_members)) {
                dialog.dismiss()
                startActivity(Intent(this@GroupChatActivity,com.familyrecipes.android.ui.settings.GroupSettingsActivity::class.java).putExtra("group_id",groupId))
            })
            body.addView(Ui.text(this@GroupChatActivity, s(R.string.chat_member_hint), 14f))
            if(members.none { it.userId != userId }) body.addView(Ui.text(this@GroupChatActivity, s(R.string.chat_no_members)))
            members.forEach { member ->
                val id = member.userId ?: return@forEach
                val name = member.nickname?.takeIf { it.isNotBlank() } ?: member.user?.username ?: getString(R.string.chat_member_fallback,id)
                val row = Ui.row(this@GroupChatActivity)
                val avatar=com.familyrecipes.android.ui.design.UserAvatar.create(this@GroupChatActivity, member.user?.username ?: name, member.user?.avatar)
                if(id != userId){
                    avatar.isFocusable=true
                    avatar.setOnClickListener{
                        dialog.dismiss()
                        startActivity(Intent(this@GroupChatActivity,com.familyrecipes.android.ui.profile.UserProfileActivity::class.java)
                            .putExtra(com.familyrecipes.android.ui.profile.UserProfileActivity.EXTRA_USER_ID,id)
                            .putExtra(com.familyrecipes.android.ui.profile.UserProfileActivity.EXTRA_USERNAME,name)
                            .putExtra(com.familyrecipes.android.ui.profile.UserProfileActivity.EXTRA_AVATAR,member.user?.avatar))
                    }
                }
                row.addView(avatar, LinearLayout.LayoutParams(dp(44),dp(44)))
                row.addView(Ui.button(this@GroupChatActivity, if(id == userId) "$name · ${s(R.string.chat_you)}" else "@$name") {
                    if(id != userId) {
                        val input = binding.etMessage
                        val start = if(typedAt != null && input.text.getOrNull(typedAt) in listOf('@', '＠')) typedAt else input.selectionStart.coerceAtLeast(0)
                        val end = if(start == typedAt) start + 1 else input.selectionEnd.coerceAtLeast(start)
                        val label = "@$name"
                        val inserted = android.text.SpannableStringBuilder("$label ")
                        inserted.setSpan(MentionSpan(id,label),0,label.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        input.text.replace(start,end,inserted); input.setSelection(start+inserted.length)
                        dialog.dismiss(); input.requestFocus()
                    }
                }, LinearLayout.LayoutParams(0,-2,1f))
                body.addView(row)
            }
        } }
        load()
    }
    private fun hideEmoji() {
        binding.emojiPanel.visibility = View.GONE
        binding.btnSticker.isSelected = false
    }
    private fun showEmoji() {
        if(binding.emojiPanel.visibility == View.VISIBLE) { hideEmoji(); return }
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(binding.etMessage.windowToken, 0)
        val root = binding.emojiContent
        root.removeAllViews()
        val emoji = listOf(
            "😊","🥰","😂","🥺",
            "😋","🤤","😍","🥳",
            "👍","👏","❤️","😅",
            "🍚","🍜","🥟","🍲",
            "🥬","🥕","🥩","🍤"
        )
        emoji.chunked(5).forEach { line ->
            val row = Ui.row(this)
            line.forEach { face -> row.addView(Ui.button(this,face) {
                val input=binding.etMessage
                val start=input.selectionStart.coerceAtLeast(0)
                val end=input.selectionEnd.coerceAtLeast(0)
                input.text.replace(minOf(start,end),maxOf(start,end),face)
                input.setSelection(minOf(start,end)+face.length)
            }.apply { textSize=26f; contentDescription=face; minHeight=dp(44);insetTop=0;insetBottom=0
                backgroundTintList=android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
            }, LinearLayout.LayoutParams(0,dp(44),1f)) }
            root.addView(row)
        }
        binding.emojiPanel.visibility=View.VISIBLE
        binding.btnSticker.isSelected=true
    }

    private fun launchChatCamera() {
        try {
            val f = java.io.File.createTempFile("chat-cam-", ".jpg", cacheDir)
            pendingCameraFile = f
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
            cameraCapture.launch(uri)
        } catch (e: Exception) {
            pendingCameraFile?.delete()
            pendingCameraFile = null
            Ui.toast(this, e)
        }
    }

    private fun showShare() {
        hideEmoji()
        val (dialog, root)=sheet()
        root.setPadding(dp(12), dp(12), dp(12), dp(14))
        val actions=listOf(
            Triple(s(R.string.chat_send_photo), R.drawable.ic_photo_album, { dialog.dismiss(); stickerPicker.launch("image/*") }),
            Triple(s(R.string.chat_take_photo), R.drawable.ic_scan_square, { dialog.dismiss(); launchChatCamera() }),
            Triple(s(R.string.chat_share_recipe), R.drawable.ic_recipe_open_book, { dialog.dismiss(); recipePicker.launch(Intent(this, RecipePickerActivity::class.java)) }),
            Triple(s(R.string.menu_title), R.drawable.ic_ui_order, { dialog.dismiss(); chooseMeal("order") }),
            Triple(s(R.string.chat_multi_ingredients), R.drawable.ic_ui_produce, { dialog.dismiss(); showMultiShare(true) }),
            Triple(s(R.string.chat_multi_preferences), R.drawable.ic_favorite_border, { dialog.dismiss(); showMultiShare(false) })
        )
        actions.chunked(3).forEach { trio ->
            val row = Ui.row(this)
            trio.forEach { (title, icon, action) ->
                val mini = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = android.view.Gravity.CENTER
                    setPadding(dp(6), dp(10), dp(6), dp(10))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Ui.surface)
                        cornerRadius = dp(14).toFloat()
                        setStroke(dp(1), Ui.outline)
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { action() }
                }
                mini.addView(ImageView(this).apply {
                    setImageResource(icon)
                    imageTintList = android.content.res.ColorStateList.valueOf(Ui.iconColor(icon))
                }, LinearLayout.LayoutParams(dp(24), dp(24)))
                mini.addView(Ui.text(this, title, 12f, true).apply {
                    gravity = android.view.Gravity.CENTER
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(5), 0, 0)
                })
                row.addView(mini, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                })
            }
            root.addView(row)
        }
    }
    private data class MultiPick(val label: String, val detail: String, val message: String, val kind: String = "")

    private fun sendText(content: String) {
        if (content.isBlank()) return
        if (content.length > 4000) { toast(s(R.string.chat_length)); return }
        lifecycleScope.launch {
            try {
                DraftWrites.flush()
                ChatRepository.enqueue(account, groupId, content)
                requestSync()
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) { Ui.toast(this@GroupChatActivity, e) }
        }
    }

    private fun showMultiShare(ingredients: Boolean) {
        val (dialog, root) = sheet(s(if (ingredients) R.string.chat_pick_ingredients else R.string.chat_pick_preferences))
        val body = Ui.box(this, 0)
        val count = Ui.text(this, "", 13f).apply { setTextColor(Ui.muted); setPadding(dp(4), dp(6), 0, 0) }
        var picks: List<MultiPick> = emptyList()
        val selected = mutableSetOf<Int>()
        val send = Ui.button(this, s(R.string.chat_send_selected), true) {
            val chosen = selected.sorted().mapNotNull { picks.getOrNull(it) }
            if (chosen.isEmpty()) return@button
            val content = if (ingredients) {
                buildString {
                    append(s(R.string.chat_share_ingredients_title)).append('\n')
                    chosen.forEach { append("• ").append(it.label).append('\n') }
                }.trim()
            } else {
                buildString {
                    append(s(R.string.chat_share_preferences_title)).append('\n')
                    listOf("LIKE" to R.string.preference_like, "AVOID" to R.string.preference_avoid).forEach { (kind, label) ->
                        val group = chosen.filter { it.kind == kind }
                        if (group.isNotEmpty()) append(getString(label)).append("：").append(group.joinToString("、") { it.message }).append('\n')
                    }
                }.trim()
            }
            dialog.dismiss()
            sendText(content)
        }.apply { isEnabled = false; alpha = 0.45f }
        root.addView(body, LinearLayout.LayoutParams(-1, -2))
        root.addView(count, LinearLayout.LayoutParams(-1, -2))
        root.addView(send, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        fun render() {
            body.removeAllViews()
            if (picks.isEmpty()) {
                body.addView(Ui.text(this, s(if (ingredients) R.string.chat_empty_inventory else R.string.chat_empty_preferences), 15f))
                count.text = ""
                send.isEnabled = false
                send.alpha = 0.45f
                return
            }
            picks.forEachIndexed { index, pick ->
                val row = Ui.row(this).apply { setPadding(0, 0, 0, dp(2)) }
                val check = CheckBox(this).apply {
                    text = pick.label
                    textSize = 15f
                    setTextColor(Ui.ink)
                    isChecked = false
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) selected.add(index) else selected.remove(index)
                        count.text = getString(R.string.chat_selected_count, selected.size)
                        send.isEnabled = selected.isNotEmpty()
                        send.alpha = if (selected.isEmpty()) 0.45f else 1f
                    }
                }
                row.addView(check, LinearLayout.LayoutParams(0, -2, 1f))
                if (pick.detail.isNotBlank()) {
                    row.addView(Ui.text(this, pick.detail, 12f).apply { setTextColor(Ui.muted); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END },
                        LinearLayout.LayoutParams(0, -2, 0.55f))
                }
                body.addView(row)
            }
            count.text = getString(R.string.chat_selected_count, selected.size)
            send.isEnabled = selected.isNotEmpty()
            send.alpha = if (selected.isEmpty()) 0.45f else 1f
        }

        lifecycleScope.launch {
            try {
                picks = if (ingredients) {
                    Ui.data(ApiClient.getService().getFridgeItems()).filter { it.status != FridgeItem.STATUS_CONSUMED }.map {
                        val name = it.displayName?.takeIf { value -> value.isNotBlank() }
                            ?: it.ingredient?.name ?: getString(R.string.chat_ingredient_fallback)
                        MultiPick(name, it.amount.orEmpty(), name)
                    }
                } else {
                    Ui.data(ApiClient.getService().preferences()).map {
                        val name = it.ingredientName.takeIf { value -> value.isNotBlank() } ?: it.note.take(30)
                        val label = if (it.kind == "AVOID") getString(R.string.preference_avoid) else getString(R.string.preference_like)
                        MultiPick("$label · $name", it.recipeName.orEmpty(), name, it.kind)
                    }
                }
                if (dialog.isShowing) render()
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) {
                if (dialog.isShowing) {
                    body.removeAllViews()
                    body.addView(Ui.text(this@GroupChatActivity, s(R.string.chat_failed_load), 15f))
                    body.addView(Ui.button(this@GroupChatActivity, s(R.string.chat_failed_load)) { dialog.dismiss(); showMultiShare(ingredients) })
                }
            }
        }
    }

    private fun chooseMeal(kind: String) {
        val (dialog,root)=sheet(s(R.string.menu_title))
        val body=Ui.box(this,0);root.addView(body)
        fun load() { lifecycleScope.launch {
            body.removeAllViews();body.addView(Ui.text(this@GroupChatActivity,s(R.string.chat_loading)))
            try {
                val kitchens=Ui.data(ApiClient.getAccountService(account).getKitchens())
                val meals=kitchens.flatMap { kitchen -> Ui.data(ApiClient.getAccountService(account).meals(kitchen.id!!)) }
                    .distinctBy { it.id }
                    .sortedWith(compareByDescending<MealArrangement> { it.dishes.isNotEmpty() }.thenByDescending { it.id ?: 0L })
                if(!dialog.isShowing) return@launch
                body.removeAllViews()
                if(meals.isEmpty()) {
                    dialog.dismiss()
                    val kitchen=kitchens.firstOrNull { it.groupId==groupId } ?: kitchens.firstOrNull { it.id==PreferenceManager.currentKitchenId }
                    startActivity(Intent(this@GroupChatActivity,com.familyrecipes.android.ui.meal.MealEditorActivity::class.java)
                        .putExtra("kind",kind).putExtra("kitchen_id",kitchen?.id?:0L))
                    return@launch
                }
                meals.forEach { meal ->
                    val meta=listOfNotNull(kitchens.find{it.id==meal.kitchenId}?.name,meal.mealDate,meal.meal?.let{UiStrings.domain(it)})
                        .filter{it.isNotBlank()}.joinToString(" · ")
                    val dishesPreview=meal.dishes.joinToString("、"){it.name}
                    val subtitle=listOf(meta, dishesPreview).filter{it.isNotBlank()}.joinToString(" · ")
                    val itemRow=Ui.row(this@GroupChatActivity).apply {
                        setPadding(dp(10), dp(8), dp(10), dp(8))
                        background=android.graphics.drawable.GradientDrawable().apply {
                            setColor(Ui.surface)
                            cornerRadius=dp(12).toFloat()
                            setStroke(dp(1), Ui.outline)
                        }
                        isClickable=true
                        isFocusable=true
                        setOnClickListener {
                            confirmShare(meal.title) {
                                val prefix=if(kind=="order") "点菜" else "备菜"
                                val content="$prefix：${meal.title}\n${meal.dishes.joinToString("、"){it.name}}\nfamilyrecipes://meal/${meal.id}"
                                ChatRepository.enqueue(account,groupId,content,"meal_share",meal.id)
                                dialog.dismiss()
                            }
                        }
                    }
                    val col=Ui.box(this@GroupChatActivity, 0).apply { setBackgroundColor(android.graphics.Color.TRANSPARENT) }
                    col.addView(Ui.text(this@GroupChatActivity, meal.title, 14.5f, true).apply { maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END; setPadding(0,0,0,0) })
                    if(subtitle.isNotBlank()) col.addView(Ui.text(this@GroupChatActivity, subtitle, 12f).apply { setTextColor(Ui.muted); maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END; setPadding(0,dp(2),0,0) })
                    itemRow.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                    itemRow.addView(Ui.text(this@GroupChatActivity, "›", 16f, true).apply { setTextColor(Ui.muted); setPadding(dp(8),0,0,0) })
                    body.addView(itemRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin=dp(6) })
                }
            } catch(e:CancellationException) { throw e }
              catch(_:Exception) { body.removeAllViews();body.addView(Ui.button(this@GroupChatActivity,s(R.string.chat_failed_load)){load()}) }
        } }
        load()
    }
    private fun confirmShare(title: String, send: suspend () -> Unit) {
        AlertDialog.Builder(this).setTitle(R.string.chat_send_confirm).setMessage("$title\n\n${s(R.string.chat_share_hint)}")
            .setNegativeButton(R.string.chat_cancel,null).setPositiveButton(R.string.chat_send) { _,_ -> lifecycleScope.launch {
                try { send(); requestSync() }
                catch(e:CancellationException) { throw e }
                catch(e:Exception) { Ui.toast(this@GroupChatActivity,e) }
            } }.show()
    }
    /** Translate one message on demand; the result stays in the bubble once ready. */
    private fun translateMessage(message: Message) {
        val id = message.id ?: return
        if (translatingIds.contains(id)) return
        translatingIds.add(id)
        adapter.translating = translatingIds.toSet()
        adapter.notifyDataSetChanged()
        lifecycleScope.launch {
            try {
                var translation = ChatRepository.translate(account, groupId, id)
                var tries = 0
                while (translation?.status == "pending" && tries < 4) {
                    delay(1500); tries++
                    translation = ChatRepository.translate(account, groupId, id)
                }
                if (translation?.status != "ready" || translation.text.isNullOrBlank())
                    Toast.makeText(this@GroupChatActivity, R.string.chat_translation_unavailable, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@GroupChatActivity, R.string.chat_translation_unavailable, Toast.LENGTH_SHORT).show()
            } finally {
                translatingIds.remove(id)
                adapter.translating = translatingIds.toSet()
                adapter.notifyDataSetChanged()
            }
        }
    }

    /** 撤回自己 2 分钟内的消息；服务端做时间与身份校验，并同步写入本地 Room 缓存以防列表回弹。 */
    private fun recallMessage(message: Message) {
        val id = message.id ?: return
        lifecycleScope.launch {
            try {
                val updated = Ui.data(ApiClient.getAccountService(account).recallMessage(
                    mapOf("group_id" to groupId, "message_id" to id)))
                ChatRepository.saveServerMessage(account, groupId, updated)
                val index = messages.indexOfFirst { it.id == id }
                if (index >= 0) messages[index] = updated else messages.add(updated)
                adapter.notifyDataSetChanged()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Ui.toast(this@GroupChatActivity, e) }
        }
    }

    private fun pendingAction(message: Message) {
        val clientId=message.clientMessageId?:return
        lifecycleScope.launch {
            val pending=LocalStore.instance.records().get(account,"outbox",clientId)?.let{json.fromJson(it,PendingMessage::class.java)}?:return@launch
            val queue=DeliveryPolicy.ordered(LocalStore.instance.records().list(account,"outbox").map{json.fromJson(it.json,PendingMessage::class.java)}.filter{it.groupId==groupId})
            val blockedByEarlier=queue.takeWhile{it.clientId!=clientId}.any{it.state in setOf("failed","auth","unavailable")}
            val actions=mutableListOf<Pair<String,()->Unit>>()
            if(pending.state !in listOf("auth","unavailable"))actions.add(s(R.string.social_retry_one) to {
                lifecycleScope.launch{try{ChatRepository.retryPending(account,groupId,clientId);requestSync()}
                    catch(e:CancellationException){throw e}catch(e:Exception){Ui.toast(this@GroupChatActivity,e)}}
            })
            if(pending.type=="text" && pending.errorKind=="invalid")actions.add(s(R.string.social_edit_failed) to {
                val input=Ui.field(this@GroupChatActivity,s(R.string.ui_17e8e26968),ChatMentions.decode(pending.content).toString(),true)
                val edit=AlertDialog.Builder(this@GroupChatActivity).setTitle(R.string.social_edit_failed).setView(input)
                    .setNegativeButton(R.string.social_cancel,null).setPositiveButton(R.string.social_send,null).create()
                edit.setOnShowListener{edit.getButton(-1).setOnClickListener{
                    val content=input.text.toString().trim()
                    if(content.isBlank() || content.length>4000){input.error=s(R.string.chat_length);return@setOnClickListener}
                    edit.getButton(-1).isEnabled=false
                    lifecycleScope.launch{try{ChatRepository.editFailed(account,groupId,clientId,content);edit.dismiss();requestSync()}
                        catch(e:CancellationException){throw e}catch(e:Exception){Ui.toast(this@GroupChatActivity,e);edit.getButton(-1).isEnabled=true}}
                }};edit.show()
            })
            actions.add(s(R.string.chat_remove_pending) to {lifecycleScope.launch{try{ChatRepository.removePending(account,clientId);requestSync()}
                catch(e:CancellationException){throw e}catch(e:Exception){Ui.toast(this@GroupChatActivity,e)}}})
            Ui.chooseSheet(this@GroupChatActivity,if(blockedByEarlier)s(R.string.social_retry_queued) else if(message.localError=="network")s(R.string.chat_offline) else message.localError?:s(R.string.chat_pending),actions.map{it.first}){picked->
                picked.firstOrNull()?.let{actions.getOrNull(it)?.second?.invoke()}
            }
        }
    }
    private fun dp(n:Int)=(resources.displayMetrics.density*n).toInt()
    private fun toast(text:String) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show() }
}
