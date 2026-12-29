package com.example.schedule

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent

internal class SourceState(
    val url: String,
    val onUrl: (String) -> Unit,
    val status: String,
    val loading: Boolean,
    val onLoad: () -> Unit,
    val groups: List<String>,
    val current: String,
    val onPick: (String) -> Unit
)

internal class UpdateState(
    val info: Updater.Info?,
    val msg: String,
    val progress: Int,
    val busy: Boolean,
    val onCheck: () -> Unit,
    val onInstall: () -> Unit
)

private class MenuItem(val icon: String, val title: String, val sub: String, val page: Int)

@Composable
internal fun SettingsTab(page: Int, setPage: (Int) -> Unit, src: SourceState, upd: UpdateState) {
    val ctx = LocalContext.current
    when (page) {
        1 -> Page("Источник", { setPage(0) }) { SourcePage(src) }
        2 -> Page("Виджеты", { setPage(0) }) { WidgetsPage(ctx) }
        3 -> Page("Оформление", { setPage(0) }) { AppearancePage() }
        4 -> Page("Уведомления", { setPage(0) }) { NotificationsPage(ctx) }
        5 -> Page("Сервер чатов", { setPage(0) }) { ServerPage(ctx) }
        6 -> Page("Обновление", { setPage(0) }) { UpdatePage(upd) }
        7 -> Page("Оформление чата", { setPage(0) }) { ChatThemePage() }
        8 -> Page("Музыка", { setPage(0) }) { MusicPage() }
        else -> Page("Ещё") { MenuPage(setPage, upd.info != null) }
    }
}

@Composable
private fun MenuPage(setPage: (Int) -> Unit, hasUpdate: Boolean) {
    val items = listOf(
        MenuItem("🔗", "Источник расписания", "Ссылка и выбор группы", 1),
        MenuItem("🧩", "Виджеты", "Добавить на рабочий стол", 2),
        MenuItem("🎨", "Оформление", "Тема, цвет, снег, стекло", 3),
        MenuItem("💬", "Оформление чата", "Цвет сообщений, фон, своё фото", 7),
        MenuItem("🎵", "Музыка", "Мини-плеер и текст песни", 8),
        MenuItem("🔔", "Уведомления", "Напоминания о парах и чатах", 4),
        MenuItem("☁️", "Сервер чатов", "Подключение Supabase", 5),
        MenuItem("⬆️", "Обновление", if (hasUpdate) "Доступна новая версия!" else "Сборка ${BuildConfig.VERSION_CODE}", 6)
    )
    items.forEach { m ->
        GlassCard(Modifier.fillMaxWidth().clickable { setPage(m.page) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.icon, fontSize = 26.sp, modifier = Modifier.padding(end = 14.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(m.sub, fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f))
                }
                Text("›", fontSize = 24.sp)
            }
        }
    }
}

// ---------------------------------------------------------------- Источник

@Composable
private fun SourcePage(s: SourceState) {
    GlassCard(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = s.url,
            onValueChange = s.onUrl,
            label = { Text("Ссылка на расписание") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Box(Modifier.padding(top = 12.dp)) {
            GlassButton(if (s.loading) "Загрузка…" else "Загрузить", accent = true) {
                if (!s.loading) s.onLoad()
            }
        }
        if (s.status.isNotEmpty()) {
            Text(
                s.status, fontSize = 13.sp, color = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.padding(top = 10.dp)
            )
        }
    }
    if (s.groups.isNotEmpty()) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Ваша группа", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            s.groups.forEach { g ->
                val sel = g == s.current
                Row(
                    Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (sel) Color(0x33FFFFFF) else Color.Transparent)
                        .clickable { s.onPick(g) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (sel) "✓" else "○", fontWeight = FontWeight.Bold)
                    Text(g, Modifier.padding(start = 10.dp))
                }
            }
        }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Text("Что можно вставить", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "• Ссылку на календарь .ics (в том числе webcal://)\n" +
                "• Ссылку на Google Таблицу: Файл → Поделиться → Опубликовать в интернете → скопировать ссылку",
            Modifier.padding(top = 6.dp),
            fontSize = 13.sp,
            color = Color.White.copy(alpha = 0.75f)
        )
    }
}

// ---------------------------------------------------------------- Виджеты

private class WInfo(val name: String, val size: String, val desc: String, val cls: Class<*>)

@Composable
private fun WidgetsPage(ctx: Context) {
    val infos = listOf(
        WInfo("Маленький", "2×2", "Следующий урок: предмет, время и кабинет", SmallWidget::class.java),
        WInfo("Широкий", "4×2", "Следующий урок и три ближайших после него", WideWidget::class.java),
        WInfo("Список", "4×3", "Все пары ближайшего дня", ListWidget::class.java)
    )
    infos.forEach { w ->
        GlassCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${w.name} · ${w.size}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        w.desc, fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                GlassButton("Добавить", accent = true) { pinWidget(ctx, w.cls) }
            }
        }
    }
    Text(
        "Цвет виджета зависит от предмета. Размер можно менять после установки на рабочий стол.",
        fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
    )
}

// ---------------------------------------------------------------- Оформление

@Composable
private fun AppearancePage() {
    val accent = Settings.accentPair()
    val switchColors = SwitchDefaults.colors(
        checkedTrackColor = accent.a,
        checkedThumbColor = Color.White,
        uncheckedTrackColor = Color(0x33FFFFFF),
        uncheckedThumbColor = Color(0xCCFFFFFF)
    )
    val sliderColors = SliderDefaults.colors(
        thumbColor = Color.White,
        activeTrackColor = accent.a,
        inactiveTrackColor = Color(0x33FFFFFF)
    )

    GlassCard(Modifier.fillMaxWidth()) {
        Text("Тема фона", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Row(
            Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Themes.forEachIndexed { i, t ->
                GlassChip(t.name, i == Settings.theme) { Settings.saveTheme(i) }
            }
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text("Цвет приложения", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Row(
            Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Accents.forEachIndexed { i, a ->
                val sel = i == Settings.accent
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(a.a, a.b)))
                        .then(if (sel) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                        .clickable { Settings.saveAccent(i) }
                )
            }
        }
        Text("Кнопки, вкладки, свои сообщения в чате", Modifier.padding(top = 8.dp), fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f))
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("❄️ Снег", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Switch(checked = Settings.snow, onCheckedChange = { Settings.saveSnow(it) }, colors = switchColors)
        }
        if (Settings.snow) {
            Text("Количество снежинок: ${Settings.snowCount}", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = Color.White.copy(alpha = 0.75f))
            Slider(
                value = Settings.snowCount.toFloat(),
                onValueChange = { Settings.saveSnowCount(it.toInt()) },
                valueRange = 10f..200f,
                colors = sliderColors
            )
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text("Прозрачность стекла", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Slider(
            value = Settings.glass,
            onValueChange = { Settings.saveGlass(it) },
            valueRange = 0.08f..0.40f,
            colors = sliderColors
        )
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text("Карточка следующей пары", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassChip("Цвет предмета", !Settings.cardByAccent) { Settings.saveCardByAccent(false) }
            GlassChip("Цвет приложения", Settings.cardByAccent) { Settings.saveCardByAccent(true) }
        }
    }
}

// ---------------------------------------------------------------- Уведомления

@Composable
private fun NotificationsPage(ctx: Context) {
    var perm by remember { mutableStateOf(Notify.canPost(ctx)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        perm = ok
    }
    val needPerm = Build.VERSION.SDK_INT >= 33 && !perm
    val accent = Settings.accentPair()

    GlassCard(Modifier.fillMaxWidth()) {
        Text("Напоминание перед парой", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Row(
            Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(0, 5, 10, 15, 30).forEach { m ->
                GlassChip(if (m == 0) "Выкл" else "$m мин", Settings.remind == m) {
                    Settings.saveRemind(m)
                    if (m > 0 && needPerm) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    Notify.scheduleLesson(ctx)
                }
            }
        }
        Text(
            "Время срабатывания может отличаться на пару минут — так работает экономия батареи Android.",
            Modifier.padding(top = 8.dp), fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
        )
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Новые сообщения", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Сразу, пока приложение запущено; когда закрыто — проверка примерно раз в 15 минут",
                    fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
                )
            }
            Switch(
                checked = Settings.chatNotify,
                onCheckedChange = {
                    Settings.saveChatNotify(it)
                    if (it && needPerm) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    Notify.scheduleChat(ctx)
                },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = accent.a,
                    checkedThumbColor = Color.White,
                    uncheckedTrackColor = Color(0x33FFFFFF),
                    uncheckedThumbColor = Color(0xCCFFFFFF)
                )
            )
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Напоминания о ДЗ", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Если у домашнего задания есть срок: вечером накануне и утром в день сдачи",
                    fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
                )
            }
            Switch(
                checked = Settings.homeworkRemind,
                onCheckedChange = {
                    Settings.saveHomeworkRemind(it)
                    if (it && needPerm) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    Notify.scheduleHomework(ctx)
                },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = accent.a,
                    checkedThumbColor = Color.White,
                    uncheckedTrackColor = Color(0x33FFFFFF),
                    uncheckedThumbColor = Color(0xCCFFFFFF)
                )
            )
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Предпросмотр ссылок в чате", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Приложение открывает ссылку, чтобы показать заголовок. Сайт при этом видит ваш IP-адрес",
                    fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
                )
            }
            Switch(
                checked = Settings.linkPreview,
                onCheckedChange = { Settings.saveLinkPreview(it) },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = accent.a,
                    checkedThumbColor = Color.White,
                    uncheckedTrackColor = Color(0x33FFFFFF),
                    uncheckedThumbColor = Color(0xCCFFFFFF)
                )
            )
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            if (needPerm) "Разрешение на уведомления не выдано" else "Разрешение на уведомления есть",
            fontSize = 14.sp, color = Color.White.copy(alpha = 0.8f)
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (needPerm) {
                GlassButton("Разрешить", accent = true) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
            GlassButton("Проверить") {
                Notify.post(ctx, 999, Notify.CH_LESSON, "🔔 Проверка", "Уведомления работают")
            }
        }
    }
}

// ---------------------------------------------------------------- Сервер

@Composable
private fun ServerPage(ctx: Context) {
    GlassCard(Modifier.fillMaxWidth()) {
        Text("Подключение к Supabase", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "Адрес проекта и публичный ключ подключаются автоматически при установке приложения. " +
                "Вводить или менять их вручную не требуется.",
            Modifier.padding(top = 8.dp),
            fontSize = 13.sp,
            color = Color.White.copy(alpha = 0.8f)
        )
        Text(
            if (Api.configured()) "Статус: настройки подключения загружены."
            else "Статус: настройки подключения не найдены. Проверьте конфигурацию сборки.",
            Modifier.padding(top = 12.dp),
            fontSize = 13.sp,
            color = Color.White.copy(alpha = 0.9f)
        )
    }
}

// ---------------------------------------------------------------- Обновление

@Composable
private fun UpdatePage(u: UpdateState) {
    var repo by remember { mutableStateOf(Settings.repo) }
    val accent = Settings.accentPair()

    GlassCard(Modifier.fillMaxWidth()) {
        Text("Установлена сборка ${BuildConfig.VERSION_CODE}", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = repo,
            onValueChange = { repo = it; Settings.saveRepo(it.trim()) },
            label = { Text("Репозиторий GitHub (владелец/имя)") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
        )
        Box(Modifier.padding(top = 12.dp)) {
            GlassButton(if (u.busy) "Подождите…" else "Проверить обновления", accent = true) {
                if (!u.busy) u.onCheck()
            }
        }
        if (u.msg.isNotEmpty()) {
            Text(u.msg, Modifier.padding(top = 10.dp), fontSize = 13.sp, color = Color.White.copy(alpha = 0.85f))
        }
    }

    val info = u.info
    if (info != null) {
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Доступна сборка ${info.build}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (info.notes.isNotBlank()) {
                Text(info.notes.take(300), Modifier.padding(top = 6.dp), fontSize = 13.sp, color = Color.White.copy(alpha = 0.75f))
            }
            Box(Modifier.padding(top = 12.dp)) {
                GlassButton(
                    if (u.progress >= 0) "Скачиваю… ${u.progress}%" else "Скачать и установить",
                    accent = true
                ) {
                    if (!u.busy) u.onInstall()
                }
            }
            Text(
                "Приложение установится поверх текущего, ваши настройки и вход сохранятся.",
                Modifier.padding(top = 8.dp), fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
            )
        }
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Проверять при запуске", fontSize = 16.sp, modifier = Modifier.weight(1f))
            Switch(
                checked = Settings.autoUpdate,
                onCheckedChange = { Settings.saveAutoUpdate(it) },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = accent.a,
                    checkedThumbColor = Color.White,
                    uncheckedTrackColor = Color(0x33FFFFFF),
                    uncheckedThumbColor = Color(0xCCFFFFFF)
                )
            )
        }
    }
}


// ---------------------------------------------------------------- Музыка

@Composable
private fun MusicPage() {
    val ctx = LocalContext.current
    val accent = Settings.accentPair()
    var access by remember { mutableStateOf(NowPlaying.hasAccess(ctx)) }
    LaunchedEffect(ChatState.foreground) { access = NowPlaying.hasAccess(ctx) }

    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Мини-плеер", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Панель над нижним меню с управлением музыкой из VK Музыки и других плееров",
                    fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
                )
            }
            Switch(
                checked = Settings.miniPlayer,
                onCheckedChange = { Settings.saveMiniPlayer(it) },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = accent.a,
                    checkedThumbColor = Color.White,
                    uncheckedTrackColor = Color(0x33FFFFFF),
                    uncheckedThumbColor = Color(0xCCFFFFFF)
                )
            )
        }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Показывать, что я слушаю", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Участники чатов увидят название трека в вашем профиле, пока он играет. По умолчанию выключено",
                    fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
                )
            }
            Switch(
                checked = Settings.shareNowPlaying,
                onCheckedChange = { Settings.saveShareNowPlaying(it) },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = accent.a,
                    checkedThumbColor = Color.White,
                    uncheckedTrackColor = Color(0x33FFFFFF),
                    uncheckedThumbColor = Color(0xCCFFFFFF)
                )
            )
        }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            if (access) "Доступ к уведомлениям выдан ✓" else "Нужен доступ к уведомлениям",
            fontSize = 17.sp, fontWeight = FontWeight.Bold
        )
        Text(
            "Так Android позволяет приложению видеть, какой трек играет, и нажимать паузу и переключение. " +
                "Сами уведомления приложение не читает. Музыку по-прежнему играет VK, искать треки нужно в нём.",
            fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.padding(vertical = 8.dp)
        )
        GlassButton(if (access) "Открыть настройки доступа" else "Выдать доступ", accent = !access) {
            runCatching {
                ctx.startActivity(
                    Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
        if (!access) {
            Text(
                "Если переключатель неактивен: Настройки телефона → Приложения → это приложение → ⋮ вверху справа → " +
                    "«Разрешить ограниченные настройки», потом вернитесь и выдайте доступ.",
                fontSize = 12.sp, color = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}
