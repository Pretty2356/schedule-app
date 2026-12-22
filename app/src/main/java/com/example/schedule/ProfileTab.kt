package com.example.schedule

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ProfileTab(user: User?, onUser: (User?) -> Unit, groupName: String, goServer: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var register by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var newName by remember(user) { mutableStateOf(user?.name ?: "") }
    val me = user?.id?.let { ProfileStore.profiles[it] }
    var bio by remember(me?.bio) { mutableStateOf(me?.bio ?: "") }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                msg = "Загружаю фото…"
                ProfileStore.changeAvatar(ctx, uri)
                    .onSuccess { msg = "Фото профиля обновлено" }
                    .onFailure { msg = it.message ?: "Не удалось загрузить фото" }
                busy = false
            }
        }
    }
    fun pickAvatar() {
        if (!busy) avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Page("Профиль") {
        if (!Api.configured()) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Сервер не подключён", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Регистрация и чаты работают через бесплатный сервер Supabase. Подключите его один раз.",
                    Modifier.padding(top = 6.dp, bottom = 12.dp),
                    fontSize = 14.sp, color = Color.White.copy(alpha = 0.75f)
                )
                GlassButton("Настроить сервер", accent = true, onClick = goServer)
            }
        } else if (user == null) {
            GlassCard(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip("Вход", !register) { register = false; msg = "" }
                    GlassChip("Регистрация", register) { register = true; msg = "" }
                }
                if (register) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Имя (его увидят в чатах)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Почта") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("Пароль (от 6 символов)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                )
                Box(Modifier.padding(top = 14.dp)) {
                    GlassButton(if (busy) "Подождите…" else if (register) "Создать аккаунт" else "Войти", accent = true) {
                        if (!busy) {
                            scope.launch {
                                busy = true
                                msg = ""
                                if (register) {
                                    val r = withContext(Dispatchers.IO) { Api.signUp(ctx, email, pass, name) }
                                    r.onSuccess { logged ->
                                        if (logged) {
                                            onUser(Session.user(ctx))
                                            Notify.scheduleChat(ctx)
                                        } else {
                                            msg = "Аккаунт создан. Подтвердите почту по письму и войдите (или отключите подтверждение почты в Supabase)."
                                        }
                                    }.onFailure { msg = it.message ?: "Ошибка" }
                                } else {
                                    val r = withContext(Dispatchers.IO) { Api.signIn(ctx, email, pass) }
                                    r.onSuccess {
                                        onUser(Session.user(ctx))
                                        Notify.scheduleChat(ctx)
                                    }.onFailure { msg = it.message ?: "Ошибка" }
                                }
                                busy = false
                            }
                        }
                    }
                }
                if (msg.isNotEmpty()) {
                    Text(msg, fontSize = 13.sp, color = Color(0xFFFFD6A5), modifier = Modifier.padding(top = 10.dp))
                }
            }
        } else {
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    UserAvatar(user.id, user.name, 84, Modifier.clickable { pickAvatar() })
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(user.name, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(user.email, fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f))
                        if (groupName.isNotEmpty()) {
                            Text("Группа: $groupName", fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f))
                        }
                    }
                }
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Фото и о себе", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Это увидят другие участники чатов, когда нажмут на вашу аватарку",
                    Modifier.padding(top = 2.dp), fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
                )
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton("Выбрать фото", accent = true) { pickAvatar() }
                    if (!me?.avatarPath.isNullOrBlank()) {
                        GlassButton("Убрать фото") {
                            if (!busy) {
                                scope.launch {
                                    busy = true
                                    ProfileStore.removeAvatar(ctx)
                                        .onSuccess { msg = "Фото удалено" }
                                        .onFailure { msg = it.message ?: "Ошибка" }
                                    busy = false
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = bio,
                    onValueChange = { if (it.length <= 160) bio = it },
                    label = { Text("О себе") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                )
                Box(Modifier.padding(top = 12.dp)) {
                    GlassButton("Сохранить «О себе»") {
                        if (!busy) {
                            scope.launch {
                                busy = true
                                ProfileStore.saveBio(ctx, bio)
                                    .onSuccess { msg = "Сохранено" }
                                    .onFailure { msg = it.message ?: "Ошибка" }
                                busy = false
                            }
                        }
                    }
                }
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Имя в чатах", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                )
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton("Сохранить", accent = true) {
                        val n = newName.trim()
                        if (n.isNotEmpty() && !busy) {
                            scope.launch {
                                busy = true
                                val r = withContext(Dispatchers.IO) { Api.updateName(ctx, n) }
                                r.onSuccess {
                                    onUser(Session.user(ctx))
                                    withContext(Dispatchers.IO) { Api.Profiles.touch(ctx) }
                                    ProfileStore.refresh(ctx)
                                    msg = "Имя сохранено"
                                }.onFailure { msg = it.message ?: "Ошибка" }
                                busy = false
                            }
                        }
                    }
                    GlassButton("Выйти") {
                        Session.clear(ctx)
                        Notify.scheduleChat(ctx)
                        onUser(null)
                        msg = ""
                    }
                }
                if (msg.isNotEmpty()) {
                    Text(msg, fontSize = 13.sp, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
    }
}
