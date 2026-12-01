package com.familyrecipes.android.util

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Offline, on-device chat translation. Models download once, then no backend or LLM call. */
object OnDeviceTranslator {
    private val clients = HashMap<String, Translator>()

    suspend fun translate(text: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val source = if (hasHan(text)) TranslateLanguage.CHINESE else TranslateLanguage.ENGLISH
        val target = if (source == TranslateLanguage.CHINESE) TranslateLanguage.ENGLISH else TranslateLanguage.CHINESE
        val key = "$source-$target"
        val translator = clients.getOrPut(key) {
            Translation.getClient(TranslatorOptions.Builder()
                .setSourceLanguage(source)
                .setTargetLanguage(target)
                .build())
        }
        Tasks.await(translator.downloadModelIfNeeded(), 60, TimeUnit.SECONDS)
        val result = Tasks.await(translator.translate(text), 30, TimeUnit.SECONDS)
        result to target
    }

    private fun hasHan(value: String): Boolean = value.any {
        Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN
    }
}
