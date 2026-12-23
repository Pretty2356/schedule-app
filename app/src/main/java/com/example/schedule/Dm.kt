package com.example.schedule

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Личные чаты. Комната называется «dm:<id1>:<id2>» (id по возрастанию), поэтому у обоих
 * собеседников получается одна и та же комната. Доступ закрывает база (см. DM_SETUP.sql).
 */
object Dm {
    @Volatile
    var meId: String = ""

    /** Увеличивается, когда список личных чатов или имена изменились, — чтобы список в чатах обновился. */
    var version by mutableStateOf(0)

    private val names = ConcurrentHashMap<String, String>()

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("dm", Context.MODE_PRIVATE)

    fun roomFor(a: String, b: String): String = "dm:" + minOf(a, b) + ":" + maxOf(a, b)

    /** id собеседника по названию комнаты. */
    fun otherId(room: String): String? =
        room.removePrefix("dm:").split(":").firstOrNull { it.isNotBlank() && it != meId }

    fun title(room: String): String {
        val p = otherId(room)?.let { ProfileStore.profiles[it] }
        val name = p?.name?.ifBlank { null } ?: names[room]
        return "✉️ " + (name ?: "Личный чат")
    }

    /** Известные личные чаты этого аккаунта (из памяти телефона). */
    fun rooms(c: Context): List<String> {
        meId = Session.user(c)?.id.orEmpty()
        if (meId.isBlank()) return emptyList()
        val s = sp(c)
        val list = (s.getString("rooms", "") ?: "").split('\n').filter { it.isNotBlank() && it.contains(meId) }
        list.forEach { r ->
            if (names[r] == null) s.getString("name_$r", null)?.let { names[r] = it }
        }
        return list
    }

    /** Запоминает личный чат (и имя собеседника, если оно известно). */
    fun remember(c: Context, room: String, otherName: String?) {
        val s = sp(c)
        val cur = (s.getString("rooms", "") ?: "").split('\n').filter { it.isNotBlank() }
        var changed = false
        val edit = s.edit()
        if (room !in cur) {
            edit.putString("rooms", (cur + room).joinToString("\n"))
            changed = true
        }
        if (!otherName.isNullOrBlank() && names[room] != otherName) {
            names[room] = otherName
            edit.putString("name_$room", otherName)
            changed = true
        }
        edit.apply()
        if (changed) version += 1
    }

    /** Начинает (или продолжает) личный чат с человеком; возвращает название комнаты. */
    fun open(c: Context, me: String, otherId: String, otherName: String): String {
        meId = me
        val room = roomFor(me, otherId)
        remember(c, room, otherName)
        val app = c.applicationContext
        Thread { Api.DmRooms.ensure(app, room, me, otherId) }.start()
        return room
    }

    /** Подтягивает с сервера личные чаты, которые начали другие люди. */
    suspend fun syncFromServer(c: Context) {
        withContext(Dispatchers.IO) { Api.DmRooms.fetchRooms(c) }.onSuccess { list ->
            list.forEach { remember(c, it, null) }
        }
    }
}

/** Выбор человека для нового личного чата. */
@Composable
internal fun DmPickerDialog(meId: String, onPick: (Profile) -> Unit, onDismiss: () -> Unit) {
    val people = ProfileStore.profiles.values
        .filter { it.userId != meId }
        .sortedBy { it.name.lowercase() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый личный чат") },
        text = {
            if (people.isEmpty()) {
                Text("Других участников пока не видно. Они появятся здесь, когда зайдут в приложение с обновлённой версией.")
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    people.forEach { p ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onPick(p) }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UserAvatar(p.userId, p.name, 40)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(p.name.ifBlank { "Без имени" }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text(ProfileStore.statusText(p), fontSize = 12.sp, color = Color.Gray)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}
