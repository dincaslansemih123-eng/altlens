package com.altlens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel

class MainActivity : Activity() {

    private val BG = Color.parseColor("#0E1014")
    private val SURFACE = Color.parseColor("#171A21")
    private val BORDER = Color.parseColor("#262B35")
    private val TEXT = Color.parseColor("#F2F4F7")
    private val MUTED = Color.parseColor("#9AA3B2")
    private val TEAL = Color.parseColor("#4FD1B5")
    private val AMBER = Color.parseColor("#FFC247")
    private val DARK_ON_TEAL = Color.parseColor("#06231D")

    private val REQ_CAPTURE = 100
    private val REQ_NOTIF = 101

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var quota: Quota

    private lateinit var remainingTv: TextView
    private lateinit var remainingBar: ProgressBar
    private lateinit var statusTv: TextView
    private lateinit var budgetTv: TextView
    private lateinit var bandTv: TextView
    private lateinit var modelTv: TextView
    private lateinit var modelBtn: Button
    private lateinit var overlayTv: TextView
    private lateinit var overlayBtn: Button
    private lateinit var startBtn: Button
    private lateinit var historyTv: TextView

    private var modelReady = false
    private var modelBusy = false

    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    // ---------------------------------------------------------------- küçük yardımcılar

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun tv(text: String, sp: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = sp
        t.setTextColor(color)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(18), dp(16), dp(18), dp(16))
        val g = GradientDrawable()
        g.setColor(SURFACE)
        g.cornerRadius = dp(20).toFloat()
        g.setStroke(dp(1), BORDER)
        c.background = g
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(14)
        c.layoutParams = lp
        return c
    }

    private fun button(label: String, bg: Int, fg: Int): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.textSize = 16f
        b.setTextColor(fg)
        b.typeface = Typeface.DEFAULT_BOLD
        val g = GradientDrawable()
        g.setColor(bg)
        g.cornerRadius = dp(16).toFloat()
        b.background = g
        b.minHeight = dp(52)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(10)
        b.layoutParams = lp
        return b
    }

    private fun setButtonColor(b: Button, bg: Int, fg: Int) {
        val g = GradientDrawable()
        g.setColor(bg)
        g.cornerRadius = dp(16).toFloat()
        b.background = g
        b.setTextColor(fg)
    }

    private fun smallButton(label: String): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.textSize = 20f
        b.setTextColor(TEXT)
        val g = GradientDrawable()
        g.setColor(BORDER)
        g.cornerRadius = dp(14).toFloat()
        b.background = g
        b.minWidth = dp(56)
        b.minHeight = dp(48)
        b.setPadding(0, 0, 0, 0)
        return b
    }

    // ---------------------------------------------------------------- ekran

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        quota = Quota(this)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(BG)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(28), dp(20), dp(32))
        scroll.addView(col)

        col.addView(tv("Altlens", 28f, TEXT, true))
        col.addView(tv("Oyun altyazılarını İngilizceden Türkçeye anında çevirir. Her şey telefonda çalışır.", 14f, MUTED))

        // Süre kartı
        val quotaCard = card()
        quotaCard.addView(tv("Bugünkü çeviri süren", 13f, MUTED))
        remainingTv = tv("", 44f, TEXT, true)
        quotaCard.addView(remainingTv)
        remainingBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        remainingBar.max = 1000
        remainingBar.progressTintList = ColorStateList.valueOf(TEAL)
        remainingBar.progressBackgroundTintList = ColorStateList.valueOf(BORDER)
        val barLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8))
        barLp.topMargin = dp(8)
        remainingBar.layoutParams = barLp
        quotaCard.addView(remainingBar)
        statusTv = tv("", 14f, MUTED)
        statusTv.setPadding(0, dp(10), 0, 0)
        quotaCard.addView(statusTv)
        col.addView(quotaCard)

        // Günlük süre ayarı
        val budgetCard = card()
        budgetCard.addView(tv("Günlük süre", 13f, MUTED))
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val minus = smallButton("−")
        minus.setOnClickListener {
            quota.budgetMin = if (quota.budgetMin <= 15) 0 else quota.budgetMin - 15
            refresh()
        }
        val plus = smallButton("+")
        plus.setOnClickListener {
            quota.budgetMin = if (quota.budgetMin == 0) 15 else quota.budgetMin + 15
            refresh()
        }
        budgetTv = tv("", 20f, TEXT, true)
        budgetTv.gravity = Gravity.CENTER
        row.addView(minus)
        row.addView(budgetTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(plus)
        budgetCard.addView(row)
        budgetCard.addView(
            tv(
                "Süre dolunca çeviri durur, altyazılar sıraya alınır. Süre her gün 00:00'da yenilenir ve kaldığın yerden devam edilir. Sınırsız için 0'a kadar azalt.",
                13f, MUTED
            )
        )
        col.addView(budgetCard)

        // Altyazı alanı
        val bandCard = card()
        bandCard.addView(tv("Altyazı alanı", 13f, MUTED))
        bandTv = tv("", 16f, TEXT, true)
        bandCard.addView(bandTv)
        val seek = SeekBar(this)
        seek.max = 50
        seek.progress = quota.bandTopPct - 40
        seek.progressTintList = ColorStateList.valueOf(TEAL)
        seek.thumbTintList = ColorStateList.valueOf(TEAL)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, value: Int, fromUser: Boolean) {
                if (fromUser) {
                    quota.bandTopPct = 40 + value
                    refresh()
                }
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        bandCard.addView(seek)
        bandCard.addView(tv("Oyunun altyazısı ekranın neresindeyse o kısmı kapsayacak şekilde ayarla. Çeviri kutusu, bulunan altyazının hemen üstünde görünür.", 13f, MUTED))
        col.addView(bandCard)

        // İnternetli çeviri
        val onlineCard = card()
        val sw = android.widget.Switch(this)
        sw.text = "İnternetli çeviri (daha iyi kalite)"
        sw.setTextColor(TEXT)
        sw.textSize = 16f
        sw.isChecked = quota.online
        sw.setOnCheckedChangeListener { _, checked -> quota.online = checked }
        onlineCard.addView(sw)
        onlineCard.addView(tv("Açıkken önce internetten çevrilir, internet yoksa telefondaki modele geçilir.", 13f, MUTED))
        col.addView(onlineCard)

        // Model
        val modelCard = card()
        modelCard.addView(tv("Türkçe çeviri modeli", 13f, MUTED))
        modelTv = tv("", 16f, TEXT, true)
        modelCard.addView(modelTv)
        modelBtn = button("Modeli indir (bir kere, internet gerekir)", BORDER, TEXT)
        modelBtn.setOnClickListener { downloadModel() }
        modelCard.addView(modelBtn)
        col.addView(modelCard)

        // İzin
        val permCard = card()
        permCard.addView(tv("Ekran üstünde gösterme izni", 13f, MUTED))
        overlayTv = tv("", 16f, TEXT, true)
        permCard.addView(overlayTv)
        overlayBtn = button("İzin ver", BORDER, TEXT)
        overlayBtn.setOnClickListener { openOverlaySettings() }
        permCard.addView(overlayBtn)
        col.addView(permCard)

        startBtn = button("Çeviriyi başlat", TEAL, DARK_ON_TEAL)
        startBtn.setOnClickListener { onStartStop() }
        col.addView(startBtn)

        // Geçmiş
        val histCard = card()
        histCard.addView(tv("Son çevrilen satırlar", 13f, MUTED))
        historyTv = tv("", 14f, TEXT)
        historyTv.setPadding(0, dp(8), 0, 0)
        histCard.addView(historyTv)
        col.addView(histCard)

        setContentView(scroll)
        checkModel()
    }

    override fun onResume() {
        super.onResume()
        checkModel()
        ui.post(ticker)
    }

    override fun onPause() {
        ui.removeCallbacks(ticker)
        super.onPause()
    }

    private fun refresh() {
        val left = quota.remainingMinutes()
        if (quota.unlimited()) {
            remainingTv.text = "Sınırsız"
            remainingBar.progress = 1000
        } else {
            remainingTv.text = "$left dk kaldı"
            remainingBar.progress = (quota.remainingMs() * 1000L / (quota.budgetMin * 60_000L)).toInt()
        }
        statusTv.text = "Durum: " + CaptureService.status
        budgetTv.text = if (quota.budgetMin == 0) "Sınırsız" else "${quota.budgetMin} dk"
        bandTv.text = "Ekranın alt %${100 - quota.bandTopPct} kısmı okunuyor"

        modelTv.text = when {
            modelBusy -> "İndiriliyor…"
            modelReady -> "Hazır, internet gerekmez"
            else -> "İndirilmedi"
        }
        modelBtn.visibility = if (modelReady) android.view.View.GONE else android.view.View.VISIBLE
        modelBtn.isEnabled = !modelBusy

        val canDraw = Settings.canDrawOverlays(this)
        overlayTv.text = if (canDraw) "Verildi" else "Verilmedi"
        overlayBtn.visibility = if (canDraw) android.view.View.GONE else android.view.View.VISIBLE

        if (CaptureService.active) {
            startBtn.text = "Çeviriyi durdur"
            setButtonColor(startBtn, AMBER, Color.parseColor("#2A1D00"))
        } else {
            startBtn.text = "Çeviriyi başlat"
            setButtonColor(startBtn, TEAL, DARK_ON_TEAL)
        }

        val items = History.last(this, 12).reversed()
        historyTv.text = if (items.isEmpty()) {
            "Henüz çevrilmiş satır yok."
        } else {
            items.joinToString("\n\n") { it.first + "\n→ " + it.second }
        }
    }

    // ---------------------------------------------------------------- işlemler

    private fun checkModel() {
        val model = TranslateRemoteModel.Builder(TranslateLanguage.TURKISH).build()
        RemoteModelManager.getInstance().isModelDownloaded(model)
            .addOnSuccessListener { modelReady = it }
    }

    private fun downloadModel() {
        if (modelBusy) return
        modelBusy = true
        refresh()
        Engine.downloadModel { ok, msg ->
            modelBusy = false
            modelReady = ok
            if (!ok) {
                Toast.makeText(this, "İndirilemedi: " + (msg ?: "internet bağlantını kontrol et"), Toast.LENGTH_LONG).show()
            }
            refresh()
        }
    }

    private fun openOverlaySettings() {
        val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        startActivity(i)
    }

    private fun onStartStop() {
        if (CaptureService.active) {
            startService(Intent(this, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Önce ekran üstünde gösterme iznini ver.", Toast.LENGTH_LONG).show()
            openOverlaySettings()
            return
        }
        if (!modelReady && !quota.online) {
            Toast.makeText(this, "Önce Türkçe çeviri modelini indir.", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CAPTURE && resultCode == Activity.RESULT_OK && data != null) {
            val i = Intent(this, CaptureService::class.java)
            i.putExtra("code", resultCode)
            i.putExtra("data", data)
            startForegroundService(i)
            Toast.makeText(this, "Çeviri başladı. Şimdi oyunu aç.", Toast.LENGTH_LONG).show()
            moveTaskToBack(true)
        }
    }
}
