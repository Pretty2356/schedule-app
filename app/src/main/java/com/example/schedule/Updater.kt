package com.example.schedule

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Обновление приложения из GitHub Releases (репозиторий должен быть публичным). */
object Updater {
    class Info(val build: Int, val tag: String, val url: String, val notes: String)

    /** null в успешном результате — установлена последняя версия. */
    fun check(): Result<Info?> = runCatching {
        val repo = Settings.repo.trim()
        val conn = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "ScheduleApp")
        val code = conn.responseCode
        if (code == 404) throw Exception("Релиз не найден. Репозиторий должен быть публичным и иметь хотя бы одну сборку в Releases")
        if (code !in 200..299) throw Exception("GitHub ответил кодом $code")
        val j = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val tag = j.optString("tag_name")
        val build = tag.substringAfterLast('-').toIntOrNull() ?: throw Exception("Неизвестный формат версии: $tag")
        val assets = j.optJSONArray("assets")
        var url = ""
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) {
                    url = a.optString("browser_download_url")
                    break
                }
            }
        }
        if (url.isBlank()) throw Exception("В релизе нет файла .apk")
        if (build > BuildConfig.VERSION_CODE) Info(build, tag, url, j.optString("body")) else null
    }

    fun download(c: Context, info: Info, onProgress: (Int) -> Unit): Result<File> = runCatching {
        val dir = File(c.cacheDir, "updates")
        dir.mkdirs()
        val out = File(dir, "schedule.apk")
        val conn = URL(info.url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.instanceFollowRedirects = true
        if (conn.responseCode !in 200..299) throw Exception("Не удалось скачать (код ${conn.responseCode})")
        val total = conn.contentLengthLong
        var done = 0L
        conn.inputStream.use { input ->
            out.outputStream().use { o ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    done += n
                    if (total > 0) onProgress((done * 100 / total).toInt())
                }
            }
        }
        out
    }

    fun install(c: Context, f: File) {
        if (!c.packageManager.canRequestPackageInstalls()) {
            c.startActivity(
                Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            Toast.makeText(c, "Разрешите установку из этого приложения и нажмите «Установить» ещё раз", Toast.LENGTH_LONG).show()
            return
        }
        val uri = FileProvider.getUriForFile(c, c.packageName + ".files", f)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        c.startActivity(i)
    }
}
