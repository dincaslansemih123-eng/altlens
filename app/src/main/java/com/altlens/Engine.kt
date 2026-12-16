package com.altlens

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** Ekrandaki yazıyı okuma (OCR) ve İngilizce → Türkçe çeviri. İkisi de telefonda çalışır. */
object Engine {
    val translator: Translator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.TURKISH)
                .build()
        )
    }

    val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /** Türkçe çeviri modelini bir kereliğine indirir (internet gerekir). */
    fun downloadModel(onDone: (Boolean, String?) -> Unit) {
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener { onDone(true, null) }
            .addOnFailureListener { onDone(false, it.message) }
    }

    private val net = Executors.newSingleThreadExecutor()

    /** online=true ise önce internetli çeviri denenir, olmazsa telefondaki çeviriye düşer. deliver(null) = çevrilemedi. */
    fun translate(text: String, online: Boolean, deliver: (String?) -> Unit) {
        if (online) {
            net.execute {
                val r = try {
                    googleTranslate(text)
                } catch (e: Exception) {
                    null
                }
                if (r != null) deliver(r) else offline(text, deliver)
            }
        } else {
            offline(text, deliver)
        }
    }

    private fun offline(text: String, deliver: (String?) -> Unit) {
        translator.translate(text)
            .addOnSuccessListener { deliver(it) }
            .addOnFailureListener { deliver(null) }
    }

    private fun googleTranslate(text: String): String? {
        val url = URL(
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=tr&dt=t&q=" +
                URLEncoder.encode(text, "UTF-8")
        )
        val c = url.openConnection() as HttpURLConnection
        c.connectTimeout = 3000
        c.readTimeout = 4000
        c.setRequestProperty("User-Agent", "Mozilla/5.0")
        try {
            if (c.responseCode != 200) return null
            val body = c.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONArray(body).getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until arr.length()) {
                sb.append(arr.getJSONArray(i).optString(0, ""))
            }
            val out = sb.toString().trim()
            return if (out.isEmpty()) null else out
        } finally {
            c.disconnect()
        }
    }
}
