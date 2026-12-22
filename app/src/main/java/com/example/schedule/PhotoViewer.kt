package com.example.schedule

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

private class LoadedPhoto(val bytes: ByteArray, val bitmap: ImageBitmap)

/** Скачивает фото и уменьшает для показа (чтобы не упереться в память), оригинал оставляет для сохранения. */
private fun downloadPhoto(url: String): LoadedPhoto? = runCatching {
    val conn = URL(url).openConnection()
    conn.connectTimeout = 15000
    conn.readTimeout = 30000
    val bytes = conn.getInputStream().use { it.readBytes() }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / sample > 3000 || bounds.outHeight / sample > 3000) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@runCatching null
    LoadedPhoto(bytes, bmp.asImageBitmap())
}.getOrNull()

/** Сохраняет картинку в галерею (папка Pictures/Schedule). Работает на Android 10 и новее. */
private fun saveToGallery(c: Context, bytes: ByteArray, mime: String): Boolean = runCatching {
    if (Build.VERSION.SDK_INT < 29) return@runCatching false
    val type = mime.ifBlank { "image/jpeg" }
    val ext = when {
        type.contains("png") -> "png"
        type.contains("webp") -> "webp"
        type.contains("gif") -> "gif"
        else -> "jpg"
    }
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "schedule_${System.currentTimeMillis()}.$ext")
        put(MediaStore.Images.Media.MIME_TYPE, type)
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Schedule")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = c.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: return@runCatching false
    val out = resolver.openOutputStream(uri) ?: return@runCatching false
    out.use { it.write(bytes) }
    values.clear()
    values.put(MediaStore.Images.Media.IS_PENDING, 0)
    resolver.update(uri, values, null, null)
    true
}.getOrDefault(false)

/** Фото на весь экран: щипок и двойное касание — масштаб, «Сохранить» — в галерею. */
@Composable
internal fun PhotoViewerDialog(url: String, mime: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var photo by remember(url) { mutableStateOf<LoadedPhoto?>(null) }
    var failed by remember(url) { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(url) {
        val loaded = withContext(Dispatchers.IO) { downloadPhoto(url) }
        if (loaded == null) failed = true else photo = loaded
    }

    fun clampOffset(o: Offset, s: Float): Offset {
        val maxX = box.width * (s - 1f) / 2f
        val maxY = box.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onSizeChanged { box = it }
        ) {
            val shown = photo
            if (shown != null) {
                Image(
                    bitmap = shown.bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = {
                                if (scale > 1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            })
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val s = (scale * zoom).coerceIn(1f, 5f)
                                scale = s
                                offset = if (s > 1f) clampOffset(offset + pan, s) else Offset.Zero
                            }
                        }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                )
            } else {
                Text(
                    if (failed) "Не удалось загрузить фото" else "Загрузка фото…",
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 15.sp
                )
            }

            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassButton("✕") { onDismiss() }
                Box(Modifier.weight(1f))
                if (photo != null) {
                    GlassButton("💾 Сохранить") {
                        val data = photo?.bytes
                        if (data != null) {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { saveToGallery(ctx, data, mime) }
                                note = if (ok) "Сохранено в галерею (Pictures/Schedule)"
                                else if (Build.VERSION.SDK_INT < 29) "Сохранение работает на Android 10 и новее"
                                else "Не удалось сохранить"
                            }
                        }
                    }
                }
            }
            if (note.isNotEmpty()) {
                Text(
                    note,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
                    color = Color.White,
                    fontSize = 14.sp
                )
            }
        }
    }
}
