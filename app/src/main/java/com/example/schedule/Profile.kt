package com.example.schedule

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Профиль пользователя. secondsAgo — сколько секунд назад человек был в приложении на момент fetchedAt. */
data class Profile(
    val userId: String,
    val name: String,
    val avatarPath: String,
    val bio: String,
    val secondsAgo: Long,
    val fetchedAt: Long
)

/** Профили всех участников (общий кэш) + загрузка аватарки. */
object ProfileStore {
    var profiles by mutableStateOf<Map<String, Profile>>(emptyMap())

    /** Что сейчас слушают участники (только свежие записи). */
    var nowPlaying by mutableStateOf<Map<String, String>>(emptyMap())

    suspend fun refresh(c: Context) {
        withContext(Dispatchers.IO) { Api.Profiles.fetchAll(c) }.onSuccess { list ->
            profiles = list.associateBy { it.userId }
        }
        withContext(Dispatchers.IO) { Api.Profiles.fetchNowPlaying(c) }.onSuccess { map ->
            val now = System.currentTimeMillis()
            nowPlaying = map.filter { (_, v) -> v.first.isNotBlank() && now - v.second < 6 * 60 * 1000L }
                .mapValues { it.value.first }
        }
    }

    /** Человек сейчас в приложении: заходил не дольше ~75 секунд назад. */
    fun isOnline(p: Profile): Boolean = secondsSince(p) < 75

    private fun secondsSince(p: Profile): Long =
        p.secondsAgo + (System.currentTimeMillis() - p.fetchedAt) / 1000

    /** «в сети», «был(а) сегодня в 14:20», «был(а) вчера в 09:05», «был(а) 12.12 в 18:30». */
    fun statusText(p: Profile?): String {
        if (p == null) return "статус неизвестен"
        if (isOnline(p)) return "в сети"
        val lastMs = p.fetchedAt - p.secondsAgo * 1000
        val zdt = Instant.ofEpochMilli(lastMs).atZone(ZoneId.systemDefault())
        val time = zdt.format(DateTimeFormatter.ofPattern("HH:mm"))
        val today = LocalDate.now()
        return when (zdt.toLocalDate()) {
            today -> "был(а) сегодня в $time"
            today.minusDays(1) -> "был(а) вчера в $time"
            else -> "был(а) " + zdt.format(DateTimeFormatter.ofPattern("dd.MM")) + " в $time"
        }
    }

    /** Центрирует и обрезает фото до квадрата 512×512, учитывает поворот, отдаёт JPEG. */
    private fun prepareAvatar(c: Context, uri: Uri): ByteArray? = runCatching {
        val resolver = c.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 512 && bounds.outHeight / (sample * 2) >= 512) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return@runCatching null
        val degrees = resolver.openInputStream(uri)?.use { stream ->
            when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        val side = minOf(decoded.width, decoded.height)
        val m = Matrix().apply {
            if (degrees != 0f) postRotate(degrees)
        }
        // сначала квадрат по центру, потом поворот — размеры у квадрата не меняются
        val square = Bitmap.createBitmap(
            decoded, (decoded.width - side) / 2, (decoded.height - side) / 2, side, side, m, true
        )
        val scaled = if (square.width > 512) Bitmap.createScaledBitmap(square, 512, 512, true) else square
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
        out.toByteArray()
    }.getOrNull()

    /** Выбранное фото → новая аватарка (загрузка, обновление профиля, удаление старого файла). */
    suspend fun changeAvatar(c: Context, uri: Uri): Result<Boolean> = runCatching {
        val old = Session.user(c)?.id?.let { profiles[it] }?.avatarPath.orEmpty()
        withContext(Dispatchers.IO) {
            val bytes = prepareAvatar(c, uri) ?: throw Exception("Не удалось открыть это фото")
            val path = Api.Profiles.uploadAvatar(c, bytes).getOrThrow()
            Api.Profiles.setAvatar(c, path).getOrThrow()
            if (old.isNotBlank()) Api.Profiles.deleteAvatarFile(c, old)
        }
        refresh(c)
        true
    }

    suspend fun removeAvatar(c: Context): Result<Boolean> = runCatching {
        val old = Session.user(c)?.id?.let { profiles[it] }?.avatarPath.orEmpty()
        withContext(Dispatchers.IO) {
            Api.Profiles.setAvatar(c, null).getOrThrow()
            if (old.isNotBlank()) Api.Profiles.deleteAvatarFile(c, old)
        }
        refresh(c)
        true
    }

    suspend fun saveBio(c: Context, bio: String): Result<Boolean> = runCatching {
        withContext(Dispatchers.IO) { Api.Profiles.setBio(c, bio.trim().take(160)).getOrThrow() }
        refresh(c)
        true
    }
}

/** Небольшой кэш аватарок в памяти (имя файла меняется при каждой смене фото, поэтому устаревания нет). */
private object AvatarCache {
    private val cache = LruCache<String, ImageBitmap>(60)

    fun get(url: String): ImageBitmap? = cache.get(url)

    fun load(url: String): ImageBitmap? {
        cache.get(url)?.let { return it }
        return runCatching {
            val conn = URL(url).openConnection()
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            val bmp = conn.getInputStream().use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
            if (bmp != null) cache.put(url, bmp)
            bmp
        }.getOrNull()
    }
}

/** Аватарка пользователя: фото из профиля или круг с первой буквой имени. */
@Composable
internal fun UserAvatar(userId: String?, name: String, size: Int = 36, modifier: Modifier = Modifier) {
    val p = if (userId != null) ProfileStore.profiles[userId] else null
    val url = p?.avatarPath?.takeIf { it.isNotBlank() }?.let { Api.Profiles.publicUrl(it) }
    var bmp by remember(url) { mutableStateOf<ImageBitmap?>(if (url != null) AvatarCache.get(url) else null) }
    LaunchedEffect(url) {
        if (url != null && bmp == null) bmp = withContext(Dispatchers.IO) { AvatarCache.load(url) }
    }
    val shown = bmp
    if (shown != null) {
        Image(
            bitmap = shown,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size.dp)
                .clip(CircleShape)
                .border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape)
        )
    } else {
        Box(modifier) { Avatar(p?.name?.ifBlank { null } ?: name, size) }
    }
}

/** Карточка профиля по нажатию на аватарку в чате. */
@Composable
internal fun ProfileCardDialog(
    userId: String,
    fallbackName: String,
    onMessage: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val p = ProfileStore.profiles[userId]
    val name = p?.name?.ifBlank { null } ?: fallbackName
    val online = p != null && ProfileStore.isOnline(p)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Row {
                if (onMessage != null) {
                    TextButton(onClick = {
                        onDismiss()
                        onMessage()
                    }) { Text("✉️ Написать") }
                }
                TextButton(onClick = onDismiss) { Text("Закрыть") }
            }
        },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                UserAvatar(userId, name, 96)
                Text(
                    name, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center
                )
                Text(
                    (if (online) "● " else "") + ProfileStore.statusText(p),
                    fontSize = 14.sp,
                    color = if (online) Color(0xFF3DBE7A) else Color.Gray,
                    modifier = Modifier.padding(top = 4.dp)
                )
                ProfileStore.nowPlaying[userId]?.let { track ->
                    Text(
                        "🎵 $track", fontSize = 14.sp, color = Color(0xFF8AB4FF), textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                val bio = p?.bio.orEmpty()
                if (bio.isNotBlank()) {
                    Text(
                        bio, fontSize = 15.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 14.dp)
                    )
                }
            }
        }
    )
}
