package com.example.schedule

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.io.File

/** «0:07» из миллисекунд. */
internal fun fmtDur(ms: Long): String {
    val s = (ms / 1000).toInt().coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Запись голосового сообщения в файл .m4a (AAC). */
class VoiceRecorder(private val ctx: Context) {
    private var rec: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    fun elapsedMs(): Long = if (rec == null) 0L else System.currentTimeMillis() - startedAt

    /** true — запись началась. Нужно разрешение RECORD_AUDIO. */
    fun start(): Boolean {
        cancel()
        var r: MediaRecorder? = null
        val f = File(ctx.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
        return try {
            @Suppress("DEPRECATION")
            val created = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
            r = created
            created.setAudioSource(MediaRecorder.AudioSource.MIC)
            created.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            created.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            created.setAudioEncodingBitRate(64_000)
            created.setAudioSamplingRate(44_100)
            created.setOutputFile(f.absolutePath)
            created.prepare()
            created.start()
            rec = created
            file = f
            startedAt = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            runCatching { r?.release() }
            f.delete()
            false
        }
    }

    /** Останавливает запись. null — слишком короткая или не получилась. */
    fun stop(): Pair<File, Long>? {
        val r = rec ?: return null
        val f = file
        val dur = System.currentTimeMillis() - startedAt
        rec = null
        file = null
        val ok = try {
            r.stop()
            true
        } catch (e: Exception) {
            false
        }
        runCatching { r.release() }
        if (!ok || f == null || dur < 700L) {
            f?.delete()
            return null
        }
        return f to dur
    }

    /** Прерывает запись и удаляет файл. */
    fun cancel() {
        val r = rec
        val f = file
        rec = null
        file = null
        if (r != null) {
            runCatching { r.stop() }
            runCatching { r.release() }
        }
        f?.delete()
    }
}

/** Воспроизведение голосовых: одновременно играет только одно сообщение. */
object VoicePlayer {
    var currentId by mutableStateOf<Long?>(null)
    var playing by mutableStateOf(false)
    var positionMs by mutableStateOf(0)

    private var mp: MediaPlayer? = null
    private var prepared = false

    fun toggle(id: Long, url: String) {
        val cur = mp
        if (currentId == id && cur != null) {
            if (!prepared) return
            if (cur.isPlaying) {
                cur.pause()
                playing = false
            } else {
                cur.start()
                playing = true
            }
            return
        }
        release()
        currentId = id
        val p = MediaPlayer()
        mp = p
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            p.setDataSource(url)
            p.setOnPreparedListener {
                prepared = true
                it.start()
                playing = true
            }
            p.setOnCompletionListener { release() }
            p.setOnErrorListener { _, _, _ ->
                release()
                true
            }
            p.prepareAsync()
        } catch (e: Exception) {
            release()
        }
    }

    /** Обновляет позицию воспроизведения (вызывается раз в ~150 мс, пока играет). */
    fun tick() {
        val p = mp ?: return
        if (prepared) positionMs = runCatching { p.currentPosition }.getOrDefault(0)
    }

    fun release() {
        runCatching { mp?.release() }
        mp = null
        prepared = false
        currentId = null
        playing = false
        positionMs = 0
    }
}

/** Пузырёк голосового сообщения: кнопка play/pause, полоса прогресса, длительность. */
@Composable
internal fun VoiceBubble(m: Msg) {
    val isCur = VoicePlayer.currentId == m.id
    val playing = isCur && VoicePlayer.playing
    val total = m.durationMs.coerceAtLeast(1L)
    val pos = if (isCur) VoicePlayer.positionMs.toLong() else 0L
    val fraction = (pos.toFloat() / total.toFloat()).coerceIn(0f, 1f)

    LaunchedEffect(isCur, playing) {
        while (isCur && playing) {
            VoicePlayer.tick()
            delay(150)
        }
    }

    Row(
        Modifier.width(210.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.25f))
                .clickable { VoicePlayer.toggle(m.id, m.mediaUrl) },
            contentAlignment = Alignment.Center
        ) {
            Text(if (playing) "⏸" else "▶", fontSize = 16.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.25f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(Color.White)
                )
            }
            Text(
                "🎤 " + fmtDur(if (isCur && pos > 0L) pos else total),
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.75f),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
