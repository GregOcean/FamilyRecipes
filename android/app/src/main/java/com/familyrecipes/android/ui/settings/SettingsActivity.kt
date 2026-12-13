package com.familyrecipes.android.ui.settings

import com.familyrecipes.android.ui.design.UiStrings
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import com.familyrecipes.android.data.model.ReminderSetting
import com.familyrecipes.android.data.local.PreferenceManager
import com.familyrecipes.android.data.remote.ApiClient
import com.familyrecipes.android.ui.design.Ui
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class SettingsActivity: AppCompatActivity(){
    private var notificationButton:Button?=null
    private var initiallyLoggedIn=false
    override fun onResume() {
        super.onResume()
        refreshNotificationButton()
        if(!initiallyLoggedIn && com.familyrecipes.android.data.local.PreferenceManager.isLoggedIn()){initiallyLoggedIn=true;recreate()}
    }
    private fun refreshNotificationButton() {
        notificationButton?.text=getString(if(androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled())
            com.familyrecipes.android.R.string.ui_0439b015f3 else com.familyrecipes.android.R.string.friend_notification_enable)
    }
    private var reminderHour=17
    private var reminderMinute=0
    private var daysField:EditText?=null
    private var enabledField:CheckBox?=null
    override fun onSaveInstanceState(out:Bundle){
        daysField?.let{out.putString("days",it.text.toString())}
        enabledField?.let{out.putBoolean("enabled",it.isChecked)}
        out.putInt("hour",reminderHour);out.putInt("minute",reminderMinute)
        super.onSaveInstanceState(out)
    }
    private val permission=registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()){refreshNotificationButton()}
    override fun onCreate(state:Bundle?){super.onCreate(state)
        initiallyLoggedIn=com.familyrecipes.android.data.local.PreferenceManager.isLoggedIn()
        val root=Ui.box(this);setContentView(Ui.scroll(this,root))
        root.addView(Ui.row(this).apply{
            addView(Ui.back(this@SettingsActivity){finish()})
            addView(Ui.text(this@SettingsActivity,UiStrings.s(com.familyrecipes.android.R.string.ui_e366ccf155),20f,true),LinearLayout.LayoutParams(0,-2,1f))
        })

        // 1. 显示与语言
        root.addView(Ui.sectionHeader(this, getString(com.familyrecipes.android.R.string.settings_group_display)))
        val displayCard = Ui.card(this)
        displayCard.addView(Ui.text(this, getString(com.familyrecipes.android.R.string.appearance_title), 14f, true).apply { setTextColor(Ui.muted) })
        val appearancePrefs=getSharedPreferences("appearance",MODE_PRIVATE)
        val modes=listOf(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,AppCompatDelegate.MODE_NIGHT_NO,AppCompatDelegate.MODE_NIGHT_YES)
        val selectedMode=appearancePrefs.getInt("mode",AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        displayCard.addView(Ui.select(this,resources.getStringArray(com.familyrecipes.android.R.array.appearance_modes).toList(),modes.indexOf(selectedMode).coerceAtLeast(0)){index ->
            if(modes[index]!=appearancePrefs.getInt("mode",AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)) {
                appearancePrefs.edit().putInt("mode",modes[index]).apply()
                AppCompatDelegate.setDefaultNightMode(modes[index])
            }
        })
        displayCard.addView(Ui.text(this, UiStrings.s(com.familyrecipes.android.R.string.ui_688e2fa33f), 14f, true).apply { setTextColor(Ui.muted) })
        val languages=listOf("简体中文","English")
        val current=if(resources.configuration.locales[0].language=="en")1 else 0
        displayCard.addView(Ui.select(this,languages,current){index->if(index!=current)AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if(index==1)"en" else "zh-CN"))})
        displayCard.addView(Ui.button(this, UiStrings.s(com.familyrecipes.android.R.string.ui_3d1fffd959)) {
            startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2) })
        root.addView(displayCard)

        // 2. 通知与库存提醒
        root.addView(Ui.sectionHeader(this, getString(com.familyrecipes.android.R.string.settings_group_notify)))
        val notifyCard = Ui.card(this)
        notificationButton=Ui.button(this,getString(com.familyrecipes.android.R.string.friend_notification_enable)){
            val prefs=getSharedPreferences("message-permission",0)
            if(android.os.Build.VERSION.SDK_INT>=33 &&
                !androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled() &&
                !prefs.getBoolean("asked",false)) {
                prefs.edit().putBoolean("asked",true).apply()
                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } else startActivity(if(android.os.Build.VERSION.SDK_INT>=26)
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName)
                else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:$packageName")))
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (6 * resources.displayMetrics.density).toInt() } }
        notifyCard.addView(notificationButton)
        if (com.familyrecipes.android.data.local.PreferenceManager.isLoggedIn()) {
            var achievementSwitch:Button?=null
            fun achievementLabel():String=getString(if(PreferenceManager.achievementToasts)
                com.familyrecipes.android.R.string.achievement_toast_on else com.familyrecipes.android.R.string.achievement_toast_off)
            achievementSwitch=Ui.button(this,achievementLabel()){
                PreferenceManager.achievementToasts=!PreferenceManager.achievementToasts
                achievementSwitch?.text=achievementLabel()
            }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (6 * resources.displayMetrics.density).toInt() } }
            notifyCard.addView(achievementSwitch)
        }
        val form = Ui.box(this, 0).apply { setBackgroundColor(android.graphics.Color.TRANSPARENT) }
        fun load(){form.removeAllViews();form.addView(Ui.text(this,UiStrings.s(com.familyrecipes.android.R.string.ui_fb4ca1cf1b),13f).apply{setTextColor(Ui.muted)});lifecycleScope.launch{try{
            val setting=Ui.data(ApiClient.getService().getReminderSetting())
            form.removeAllViews()
            val enabled=CheckBox(this@SettingsActivity).apply{
                text=UiStrings.s(com.familyrecipes.android.R.string.ui_12f0a5812e)
                isChecked=state?.getBoolean("enabled")?:setting.enabled
                minHeight=(44*resources.displayMetrics.density).toInt()
                buttonTintList=android.content.res.ColorStateList.valueOf(Ui.blue)
            }
            val days=Ui.field(this@SettingsActivity,UiStrings.s(com.familyrecipes.android.R.string.ui_229e171f87),state?.getString("days")?:setting.daysBeforeExpiry.toString()).apply{inputType=android.text.InputType.TYPE_CLASS_NUMBER}
            daysField=days;enabledField=enabled
            reminderHour=state?.getInt("hour")?:setting.reminderTime?.take(2)?.toIntOrNull()?:17
            reminderMinute=state?.getInt("minute")?:setting.reminderTime?.substring(3,5)?.toIntOrNull()?:0
            fun timeLabel()=String.format(java.util.Locale.ROOT,"%02d:%02d",reminderHour,reminderMinute)
            val time=Ui.button(this@SettingsActivity,timeLabel()){}
            time.setOnClickListener{android.app.TimePickerDialog(this@SettingsActivity,{_,h,m->reminderHour=h;reminderMinute=m;time.text=timeLabel()},reminderHour,reminderMinute,true).show()}

            form.addView(enabled)
            val row = Ui.row(this@SettingsActivity)
            row.addView(days.apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = (8 * resources.displayMetrics.density).toInt() } })
            row.addView(time.apply { layoutParams = LinearLayout.LayoutParams(-2, -2) })
            form.addView(row)
            val save=Ui.button(this@SettingsActivity,UiStrings.s(com.familyrecipes.android.R.string.ui_bfa9c9ba82),true){}
            save.setOnClickListener{
                val count=days.text.toString().toIntOrNull();if(count==null||count !in 0..365){days.error=UiStrings.s(com.familyrecipes.android.R.string.ui_6983955277);return@setOnClickListener}
                save.isEnabled=false
                lifecycleScope.launch{try{
                    Ui.ok(ApiClient.getService().updateReminderSetting(setting.copy(daysBeforeExpiry=count,enabled=enabled.isChecked,reminderTime=String.format(java.util.Locale.ROOT,"%02d:%02d:00",reminderHour,reminderMinute))))
                    if(enabled.isChecked && android.os.Build.VERSION.SDK_INT>=33)permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    Toast.makeText(this@SettingsActivity,UiStrings.s(com.familyrecipes.android.R.string.ui_669e3a20e8),Toast.LENGTH_SHORT).show()
                }catch(e:CancellationException){throw e}catch(e:Exception){Ui.toast(this@SettingsActivity,e)}finally{save.isEnabled=true}}
            }
            form.addView(save)
        }catch(e:CancellationException){throw e}catch(e:Exception){form.removeAllViews();form.addView(Ui.button(this@SettingsActivity,UiStrings.s(com.familyrecipes.android.R.string.ui_729a79fdf0)){load()})}}}
        if(com.familyrecipes.android.data.local.PreferenceManager.isLoggedIn()) {
            notifyCard.addView(form)
            load()
        }
        root.addView(notifyCard)

        // 3. 提醒记录与数据
        root.addView(Ui.sectionHeader(this, getString(com.familyrecipes.android.R.string.settings_group_system)))
        val systemGroup = Ui.groupCard(this)
        if (com.familyrecipes.android.data.local.PreferenceManager.isLoggedIn()) {
            systemGroup.addView(Ui.groupRow(this, getString(com.familyrecipes.android.R.string.tag_alerts), "", com.familyrecipes.android.R.drawable.ic_tag_note) {
                startActivity(Intent(this, com.familyrecipes.android.ui.message.TagNotificationsActivity::class.java))
            })
            systemGroup.addView(Ui.groupRow(this, getString(com.familyrecipes.android.R.string.favorite_alerts), "", com.familyrecipes.android.R.drawable.ic_favorite_border) {
                startActivity(Intent(this, com.familyrecipes.android.ui.message.FavoriteNotificationsActivity::class.java))
            })
            systemGroup.addView(Ui.groupRow(this, getString(com.familyrecipes.android.R.string.backup_export_title), "HTML", com.familyrecipes.android.R.drawable.ic_export_file) {
                exportBackup()
            })
        }
        systemGroup.addView(Ui.groupRow(this, getString(com.familyrecipes.android.R.string.menu_bug_report), "", com.familyrecipes.android.R.drawable.ic_message) {
            startActivity(Intent(this, FeedbackActivity::class.java))
        })
        systemGroup.addView(Ui.groupRow(this, getString(com.familyrecipes.android.R.string.update_check_title), "", com.familyrecipes.android.R.drawable.ic_update) {
            com.familyrecipes.android.ui.update.UpdateChecker.checkManually(this)
        })
        systemGroup.addView(Ui.groupRow(
            this,
            getString(com.familyrecipes.android.R.string.about_title),
            "v${com.familyrecipes.android.BuildConfig.VERSION_NAME}",
            com.familyrecipes.android.R.drawable.ic_info,
            showDivider = false
        ) {
            startActivity(Intent(this, AboutActivity::class.java))
        })
        root.addView(systemGroup)

        // 4. 账号与安全
        if (com.familyrecipes.android.data.local.PreferenceManager.isLoggedIn()) {
            root.addView(Ui.sectionHeader(this, getString(com.familyrecipes.android.R.string.settings_group_account)))
            val accountGroup = Ui.groupCard(this).apply {
                addView(Ui.groupRow(this@SettingsActivity, getString(com.familyrecipes.android.R.string.change_password_title), "", com.familyrecipes.android.R.drawable.ic_lock) {
                    showChangePasswordDialog()
                })
                addView(Ui.groupRow(this@SettingsActivity, getString(com.familyrecipes.android.R.string.switch_account), "", com.familyrecipes.android.R.drawable.ic_person_filled) {
                    startActivity(Intent(this@SettingsActivity, AccountSwitchActivity::class.java))
                })
                addView(Ui.groupRow(
                    this@SettingsActivity,
                    getString(com.familyrecipes.android.R.string.logout),
                    "",
                    com.familyrecipes.android.R.drawable.ic_logout,
                    showDivider = false,
                    iconTint = getColor(com.familyrecipes.android.R.color.error),
                    iconBackground = getColor(com.familyrecipes.android.R.color.icon_danger_soft)
                ) {
                    com.familyrecipes.android.data.local.PreferenceManager.clearUserData()
                    startActivity(Intent(this@SettingsActivity, com.familyrecipes.android.ui.MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    finish()
                })
            }
            root.addView(accountGroup)
        }
    }


    /** 导出个人数据：服务端生成单文件 HTML，缓存到本机后交给系统分享/保存。 */
    private fun exportBackup() {
        lifecycleScope.launch {
            try {
                val body = ApiClient.getService().exportBackup()
                val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())
                val file = java.io.File(cacheDir, "family-recipes-backup-$stamp.html")
                body.byteStream().use { input -> file.outputStream().use { output -> input.copyTo(output) } }
                val uri = androidx.core.content.FileProvider.getUriForFile(this@SettingsActivity, "$packageName.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/html"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, getString(com.familyrecipes.android.R.string.backup_export_title))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(send, getString(com.familyrecipes.android.R.string.backup_export_title)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@SettingsActivity, Ui.errorMessage(this@SettingsActivity, e), Toast.LENGTH_LONG).show()
            }
        }
    }

    /** 修改密码：校验原密码与强度，成功后服务端签发新 token，旧 token 立即失效。 */
    private fun showChangePasswordDialog() {
        val pad=(20*resources.displayMetrics.density).toInt()
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(pad,pad/2,pad,0)}
        fun input(hint:Int)=EditText(this).apply{
            setHint(hint)
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            minHeight=(48*resources.displayMetrics.density).toInt()
            setSingleLine(true)
        }
        val old=input(com.familyrecipes.android.R.string.change_old_password)
        val fresh=input(com.familyrecipes.android.R.string.change_new_password)
        val confirm=input(com.familyrecipes.android.R.string.change_confirm_password)
        box.addView(old);box.addView(fresh);box.addView(confirm)
        box.addView(Ui.text(this,getString(com.familyrecipes.android.R.string.change_password_rule),13f))
        val dialog=androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(com.familyrecipes.android.R.string.change_password_title)
            .setView(box)
            .setNegativeButton(com.familyrecipes.android.R.string.change_password_cancel,null)
            .setPositiveButton(com.familyrecipes.android.R.string.change_password_save,null)
            .create()
        fun strong(value:String):Boolean{
            var letter=false;var digit=false;var symbol=false
            value.forEach{c->when{c.isLetter()->letter=true;c.isDigit()->digit=true;else->symbol=true}}
            return listOf(letter,digit,symbol).count{it}>=2
        }
        dialog.setOnShowListener{
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener{
                val oldValue=old.text.toString()
                val newValue=fresh.text.toString()
                if(oldValue.isBlank()){old.error=getString(com.familyrecipes.android.R.string.change_password_empty_old);return@setOnClickListener}
                if(newValue.length<6){fresh.error=getString(com.familyrecipes.android.R.string.change_password_short);return@setOnClickListener}
                if(newValue.toByteArray(Charsets.UTF_8).size>72||newValue.contains(' ')||!strong(newValue)){
                    fresh.error=getString(com.familyrecipes.android.R.string.change_password_weak);return@setOnClickListener
                }
                if(newValue!=confirm.text.toString()){confirm.error=getString(com.familyrecipes.android.R.string.reset_mismatch);return@setOnClickListener}
                if(newValue==oldValue){fresh.error=getString(com.familyrecipes.android.R.string.change_password_same);return@setOnClickListener}
                val save=dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                save.isEnabled=false
                lifecycleScope.launch{try{
                    val tokens=Ui.data(ApiClient.getService().changePassword(mapOf("old_password" to oldValue,"new_password" to newValue)))
                    tokens["token"]?.let{com.familyrecipes.android.data.local.PreferenceManager.updateToken(it)}
                    Toast.makeText(this@SettingsActivity,getString(com.familyrecipes.android.R.string.change_password_done),Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                }catch(e:CancellationException){throw e}catch(e:Exception){
                    fresh.error=Ui.errorMessage(this@SettingsActivity, e)
                }finally{save.isEnabled=true}}
            }
        }
        dialog.show()
    }
}
