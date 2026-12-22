package com.example.schedule

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Значение Settings.chatBg для своего фото. 0 — без фона, 1..N — готовые фоны. */
const val CHAT_BG_PHOTO = 100

class ChatBgDef(val name: String, val top: Color, val bottom: Color)

val ChatBgs = listOf(
    ChatBgDef("Полночь", Color(0xFF0B1020), Color(0xFF1F1547)),
    ChatBgDef("Рассвет", Color(0xFF3A1A4A), Color(0xFFE0735F)),
    ChatBgDef("Океан", Color(0xFF061826), Color(0xFF1C7C9C)),
    ChatBgDef("Лес", Color(0xFF08150F), Color(0xFF2F7A52)),
    ChatBgDef("Графит", Color(0xFF111114), Color(0xFF34343C)),
    ChatBgDef("Карамель", Color(0xFF2B1A12), Color(0xFFB87A45))
)

/** Свой фон чата: хранится в файле приложения, на этом телефоне. */
object ChatTheme {
    private fun file(c: Context) = File(c.filesDir, "chat_bg.jpg")

    fun hasPhoto(c: Context): Boolean = file(c).exists()

    fun loadPhoto(c: Context): ImageBitmap? = runCatching {
        BitmapFactory.decodeFile(file(c).absolutePath)?.asImageBitmap()
    }.getOrNull()

    /** Копирует выбранное фото в приложение: уменьшает до ~1600 px и учитывает поворот. */
    fun importPhoto(c: Context, uri: Uri): Boolean = runCatching {
        val resolver = c.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching false
        var sample = 1
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return@runCatching false
        val degrees = resolver.openInputStream(uri)?.use { stream ->
            when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        val bmp = if (degrees != 0f) {
            val m = Matrix().apply { postRotate(degrees) }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }
        val tmp = File(c.filesDir, "chat_bg.tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        bmp.recycle()
        tmp.copyTo(file(c), overwrite = true)
        tmp.delete()
        true
    }.getOrDefault(false)
}

/** Фон экрана чата по настройкам: ничего / готовый градиент / своё фото + затемнение. */
@Composable
internal fun ChatBackground(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val mode = Settings.chatBg
    Box(modifier) {
        if (mode == CHAT_BG_PHOTO) {
            var bmp by remember(Settings.chatBgVersion) { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(Settings.chatBgVersion) {
                bmp = withContext(Dispatchers.IO) { ChatTheme.loadPhoto(ctx) }
            }
            val img = bmp
            if (img != null) {
                Image(
                    bitmap = img,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        } else if (mode in 1..ChatBgs.size) {
            val d = ChatBgs[mode - 1]
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(d.top, d.bottom))))
        }
        if (mode != 0) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = Settings.chatBgDim.coerceIn(0f, 0.85f)))
            )
        }
    }
}

@Composable
private fun PreviewBubble(text: String, mine: Boolean) {
    val bub = Settings.chatBubblePair()
    val shape = RoundedCornerShape(
        topStart = 18.dp, topEnd = 18.dp,
        bottomEnd = if (mine) 5.dp else 18.dp,
        bottomStart = if (mine) 18.dp else 5.dp
    )
    Box(
        Modifier
            .clip(shape)
            .background(
                if (mine) Brush.linearGradient(listOf(bub.a.copy(alpha = 0.85f), bub.b.copy(alpha = 0.65f)))
                else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.08f)))
            )
            .border(1.dp, Color.White.copy(alpha = 0.25f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(text, fontSize = 14.sp)
    }
}

/** Страница «Оформление чата» в разделе «Ещё». */
@Composable
internal fun ChatThemePage() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf("") }
    val accent = Settings.accentPair()
    val sliderColors = SliderDefaults.colors(
        thumbColor = Color.White,
        activeTrackColor = accent.a,
        inactiveTrackColor = Color(0x33FFFFFF)
    )

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                msg = "Обрабатываю фото…"
                val ok = withContext(Dispatchers.IO) { ChatTheme.importPhoto(ctx, uri) }
                if (ok) {
                    Settings.bumpChatBgVersion()
                    Settings.saveChatBg(CHAT_BG_PHOTO)
                    msg = ""
                } else {
                    msg = "Не удалось открыть это фото"
                }
            }
        }
    }
    fun pickPhoto() {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text("Как будет выглядеть", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Box(
            Modifier
                .padding(top = 10.dp)
                .fillMaxWidth()
                .height(170.dp)
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(20.dp))
        ) {
            ChatBackground(Modifier.fillMaxSize())
            Column(
                Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                    PreviewBubble("Привет! Идёшь на пару?", false)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    PreviewBubble("Да, уже иду 🙂", true)
                }
            }
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text("Цвет моих сообщений", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Row(
            Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassChip("Как в приложении", Settings.chatBubble == -1) { Settings.saveChatBubble(-1) }
            Accents.forEachIndexed { i, a ->
                val sel = i == Settings.chatBubble
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(a.a, a.b)))
                        .then(if (sel) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                        .clickable { Settings.saveChatBubble(i) }
                )
            }
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text("Фон чата", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Row(
            Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassChip("Без фона", Settings.chatBg == 0) { Settings.saveChatBg(0) }
            ChatBgs.forEachIndexed { i, d ->
                GlassChip(d.name, Settings.chatBg == i + 1) { Settings.saveChatBg(i + 1) }
            }
            GlassChip("📷 Своё фото", Settings.chatBg == CHAT_BG_PHOTO) {
                if (ChatTheme.hasPhoto(ctx)) Settings.saveChatBg(CHAT_BG_PHOTO) else pickPhoto()
            }
        }
        Box(Modifier.padding(top = 12.dp)) {
            GlassButton(if (ChatTheme.hasPhoto(ctx)) "Выбрать другое фото" else "Выбрать фото из галереи") {
                pickPhoto()
            }
        }
        if (msg.isNotEmpty()) {
            Text(msg, Modifier.padding(top = 8.dp), fontSize = 13.sp, color = Color(0xFFFFB4B4))
        }
        Text(
            "Фото хранится только на этом телефоне и видно только вам.",
            Modifier.padding(top = 8.dp),
            fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
        )
    }

    if (Settings.chatBg != 0) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Затемнение фона", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(
                "Чем темнее фон, тем лучше читаются сообщения",
                Modifier.padding(top = 2.dp), fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
            )
            Slider(
                value = Settings.chatBgDim,
                onValueChange = { Settings.saveChatBgDim(it) },
                valueRange = 0f..0.8f,
                colors = sliderColors
            )
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        GlassButton("Сбросить оформление чата") {
            Settings.saveChatBubble(-1)
            Settings.saveChatBg(0)
            Settings.saveChatBgDim(0.35f)
        }
    }
}
