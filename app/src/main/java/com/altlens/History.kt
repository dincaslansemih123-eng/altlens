package com.altlens

import android.content.Context
import java.io.File

/** Çevrilen satırların kısa geçmişi (telefonda bir metin dosyasında tutulur). */
object History {
    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, "history.txt")

    @Synchronized
    fun add(ctx: Context, en: String, tr: String) {
        val f = file(ctx)
        f.appendText(en.replace('\n', ' ').replace('\t', ' ') + "\t" + tr.replace('\n', ' ') + "\n")
        val lines = f.readLines()
        if (lines.size > 200) {
            f.writeText(lines.takeLast(100).joinToString("\n") + "\n")
        }
    }

    @Synchronized
    fun last(ctx: Context, n: Int): List<Pair<String, String>> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return f.readLines().takeLast(n).mapNotNull { line ->
            val i = line.indexOf('\t')
            if (i < 0) null else Pair(line.substring(0, i), line.substring(i + 1))
        }
    }

    @Synchronized
    fun clear(ctx: Context) {
        file(ctx).delete()
    }
}
