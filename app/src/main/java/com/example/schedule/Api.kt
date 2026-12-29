package com.example.schedule

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

class User(val id: String, val email: String, val name: String)
data class Msg(
    val id: Long,
    val userId: String,
    val name: String,
    val body: String,
    val createdAt: String,
    val mediaUrl: String = "",
    val mediaType: String = "",
    val replyToId: Long? = null,
    val replyToBody: String = "",
    val durationMs: Long = 0L,
    val mediaPath: String = "",
    val pollId: Long = 0L,
    val editedAt: String = ""
)

/** SQL, который нужно один раз выполнить в Supabase (SQL Editor). */
val SETUP_SQL = """
create table if not exists public.messages (
  id bigint generated always as identity primary key,
  room text not null,
  user_id uuid not null default auth.uid(),
  name text not null,
  body text not null check (char_length(body) between 1 and 2000),
  created_at timestamptz not null default now()
);
create index if not exists messages_room_id_idx on public.messages (room, id desc);
alter table public.messages enable row level security;
drop policy if exists "read messages" on public.messages;
drop policy if exists "write messages" on public.messages;
create policy "read messages" on public.messages for select to authenticated using (true);
create policy "write messages" on public.messages for insert to authenticated with check (auth.uid() = user_id);
alter table public.messages add column if not exists media_url text;
alter table public.messages add column if not exists media_type text;
alter table public.messages add column if not exists reply_to_id bigint;
alter table public.messages add column if not exists reply_to_body text;
alter table public.messages add column if not exists edited_at timestamptz;
drop policy if exists "update own messages" on public.messages;
drop policy if exists "delete own messages" on public.messages;
create policy "update own messages" on public.messages for update to authenticated
using (auth.uid() = user_id) with check (auth.uid() = user_id);
create policy "delete own messages" on public.messages for delete to authenticated
using (auth.uid() = user_id);
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('chat-media', 'chat-media', false, 52428800,
  array['image/jpeg','image/png','image/webp','image/gif','video/mp4','video/webm','video/quicktime','audio/mp4'])
on conflict (id) do update set public = false, file_size_limit = 52428800, allowed_mime_types = excluded.allowed_mime_types;
alter table public.messages add column if not exists media_duration_ms integer;
drop policy if exists "chat media upload own folder" on storage.objects;
drop policy if exists "chat media read authenticated" on storage.objects;
create policy "chat media upload own folder" on storage.objects for insert to authenticated
with check (bucket_id = 'chat-media' and (storage.foldername(name))[1] = auth.uid()::text);
create policy "chat media read authenticated" on storage.objects for select to authenticated
using (bucket_id = 'chat-media');
create table if not exists public.message_reactions (
  id bigint generated always as identity primary key,
  message_id bigint not null references public.messages(id) on delete cascade,
  user_id uuid not null default auth.uid(),
  emoji text not null,
  created_at timestamptz not null default now(),
  unique (message_id, user_id, emoji)
);
create index if not exists message_reactions_message_idx on public.message_reactions (message_id);
alter table public.message_reactions enable row level security;
drop policy if exists "read reactions" on public.message_reactions;
drop policy if exists "add reaction" on public.message_reactions;
drop policy if exists "remove own reaction" on public.message_reactions;
create policy "read reactions" on public.message_reactions for select to authenticated using (true);
create policy "add reaction" on public.message_reactions for insert to authenticated
with check (auth.uid() = user_id);
create policy "remove own reaction" on public.message_reactions for delete to authenticated
using (auth.uid() = user_id);
create table if not exists public.room_reads (
  room text not null,
  user_id uuid not null default auth.uid(),
  last_read_id bigint not null,
  updated_at timestamptz not null default now(),
  primary key (room, user_id)
);
alter table public.room_reads enable row level security;
drop policy if exists "read room reads" on public.room_reads;
drop policy if exists "upsert own read" on public.room_reads;
create policy "read room reads" on public.room_reads for select to authenticated using (true);
create policy "upsert own read" on public.room_reads for insert to authenticated
with check (auth.uid() = user_id);
drop policy if exists "update own read" on public.room_reads;
create policy "update own read" on public.room_reads for update to authenticated
using (auth.uid() = user_id) with check (auth.uid() = user_id);
grant select, insert, update, delete on public.room_reads to authenticated;
create table if not exists public.room_typing (
  room text not null,
  user_id uuid not null default auth.uid(),
  name text not null,
  updated_at timestamptz not null default now(),
  primary key (room, user_id)
);
alter table public.room_typing enable row level security;
drop policy if exists "read typing" on public.room_typing;
drop policy if exists "insert own typing" on public.room_typing;
drop policy if exists "update own typing" on public.room_typing;
drop policy if exists "delete own typing" on public.room_typing;
create policy "read typing" on public.room_typing for select to authenticated using (true);
create policy "insert own typing" on public.room_typing for insert to authenticated
with check (auth.uid() = user_id);
create policy "update own typing" on public.room_typing for update to authenticated
using (auth.uid() = user_id) with check (auth.uid() = user_id);
create policy "delete own typing" on public.room_typing for delete to authenticated
using (auth.uid() = user_id);
grant select, insert, update, delete on public.room_typing to authenticated;
create or replace function public.touch_room_typing() returns trigger language plpgsql as $$
begin
  new.updated_at := now();
  return new;
end;
$$;
drop trigger if exists room_typing_touch on public.room_typing;
create trigger room_typing_touch before insert or update on public.room_typing
for each row execute function public.touch_room_typing();
create or replace function public.typing_now(p_room text)
returns table (user_id uuid, name text) language sql stable as $$
  select t.user_id, t.name from public.room_typing t
  where t.room = p_room and t.updated_at > now() - interval '6 seconds';
$$;
grant execute on function public.typing_now(text) to authenticated;
alter table public.messages replica identity full;
create table if not exists public.profiles (
  user_id uuid primary key default auth.uid(),
  name text not null default '',
  avatar_path text,
  bio text not null default '',
  last_seen timestamptz not null default now()
);
alter table public.profiles enable row level security;
drop policy if exists "read profiles" on public.profiles;
drop policy if exists "insert own profile" on public.profiles;
drop policy if exists "update own profile" on public.profiles;
create policy "read profiles" on public.profiles for select to authenticated using (true);
create policy "insert own profile" on public.profiles for insert to authenticated
with check (auth.uid() = user_id);
create policy "update own profile" on public.profiles for update to authenticated
using (auth.uid() = user_id) with check (auth.uid() = user_id);
grant select, insert, update on public.profiles to authenticated;
alter table public.profiles add column if not exists now_playing text;
alter table public.profiles add column if not exists now_playing_at timestamptz;
create or replace function public.touch_profile(p_name text) returns void language sql as $$
  insert into public.profiles (user_id, name, last_seen) values (auth.uid(), coalesce(p_name, ''), now())
  on conflict (user_id) do update
  set last_seen = now(),
      name = case when coalesce(p_name, '') = '' then public.profiles.name else p_name end;
$$;
grant execute on function public.touch_profile(text) to authenticated;
create or replace function public.chat_profiles()
returns table (user_id uuid, name text, avatar_path text, bio text, seconds_ago integer)
language sql stable as $$
  select p.user_id, p.name, p.avatar_path, p.bio, extract(epoch from (now() - p.last_seen))::integer
  from public.profiles p;
$$;
grant execute on function public.chat_profiles() to authenticated;
create table if not exists public.room_pins (
  room text primary key,
  message_id bigint not null,
  author text not null default '',
  preview text not null default '',
  pinned_by uuid default auth.uid(),
  pinned_at timestamptz not null default now()
);
alter table public.room_pins enable row level security;
drop policy if exists "read pins" on public.room_pins;
drop policy if exists "insert pins" on public.room_pins;
drop policy if exists "update pins" on public.room_pins;
drop policy if exists "delete pins" on public.room_pins;
create policy "read pins" on public.room_pins for select to authenticated using (true);
create policy "insert pins" on public.room_pins for insert to authenticated with check (true);
create policy "update pins" on public.room_pins for update to authenticated using (true) with check (true);
create policy "delete pins" on public.room_pins for delete to authenticated using (true);
grant select, insert, update, delete on public.room_pins to authenticated;
alter table public.room_pins drop constraint if exists room_pins_pkey;
alter table public.room_pins add primary key (room, message_id);
create table if not exists public.message_hidden (
  user_id uuid not null default auth.uid(),
  message_id bigint not null references public.messages(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (user_id, message_id)
);
alter table public.message_hidden enable row level security;
drop policy if exists "read own hidden" on public.message_hidden;
drop policy if exists "hide message for me" on public.message_hidden;
drop policy if exists "unhide own" on public.message_hidden;
create policy "read own hidden" on public.message_hidden for select to authenticated using (auth.uid() = user_id);
create policy "hide message for me" on public.message_hidden for insert to authenticated with check (auth.uid() = user_id);
create policy "unhide own" on public.message_hidden for delete to authenticated using (auth.uid() = user_id);
grant select, insert, delete on public.message_hidden to authenticated;
alter table public.messages add column if not exists poll_id bigint;
create table if not exists public.polls (
  id bigint generated always as identity primary key,
  room text not null,
  question text not null,
  options jsonb not null,
  multi boolean not null default false,
  created_by uuid default auth.uid(),
  created_at timestamptz not null default now()
);
create table if not exists public.poll_votes (
  poll_id bigint not null references public.polls(id) on delete cascade,
  user_id uuid not null default auth.uid(),
  option_idx integer not null,
  primary key (poll_id, user_id, option_idx)
);
alter table public.polls enable row level security;
alter table public.poll_votes enable row level security;
drop policy if exists "read polls" on public.polls;
drop policy if exists "create polls" on public.polls;
drop policy if exists "read votes" on public.poll_votes;
drop policy if exists "insert own vote" on public.poll_votes;
drop policy if exists "delete own vote" on public.poll_votes;
create policy "read polls" on public.polls for select to authenticated using (true);
create policy "create polls" on public.polls for insert to authenticated with check (auth.uid() = created_by);
create policy "read votes" on public.poll_votes for select to authenticated using (true);
create policy "insert own vote" on public.poll_votes for insert to authenticated with check (auth.uid() = user_id);
create policy "delete own vote" on public.poll_votes for delete to authenticated using (auth.uid() = user_id);
grant select, insert on public.polls to authenticated;
grant select, insert, delete on public.poll_votes to authenticated;
create or replace function public.vote_poll(p_poll bigint, p_option integer) returns void language plpgsql as $$
declare
  is_multi boolean;
  n integer;
begin
  select multi, jsonb_array_length(options) into is_multi, n from public.polls where id = p_poll;
  if n is null then raise exception 'poll not found'; end if;
  if p_option < 0 or p_option >= n then raise exception 'bad option'; end if;
  if exists (select 1 from public.poll_votes where poll_id = p_poll and user_id = auth.uid() and option_idx = p_option) then
    delete from public.poll_votes where poll_id = p_poll and user_id = auth.uid() and option_idx = p_option;
  else
    if not is_multi then
      delete from public.poll_votes where poll_id = p_poll and user_id = auth.uid();
    end if;
    insert into public.poll_votes (poll_id, option_idx) values (p_poll, p_option);
  end if;
end;
$$;
grant execute on function public.vote_poll(bigint, integer) to authenticated;
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('avatars', 'avatars', true, 2097152, array['image/jpeg'])
on conflict (id) do update set public = true, file_size_limit = 2097152, allowed_mime_types = excluded.allowed_mime_types;
drop policy if exists "avatars upload own folder" on storage.objects;
drop policy if exists "avatars delete own" on storage.objects;
create policy "avatars upload own folder" on storage.objects for insert to authenticated
with check (bucket_id = 'avatars' and (storage.foldername(name))[1] = auth.uid()::text);
create policy "avatars delete own" on storage.objects for delete to authenticated
using (bucket_id = 'avatars' and (storage.foldername(name))[1] = auth.uid()::text);
do $$
declare t text;
begin
  foreach t in array array['messages','message_reactions','room_reads','room_typing'] loop
    begin
      execute format('alter publication supabase_realtime add table public.%I', t);
    exception when duplicate_object or undefined_object then null;
    end;
  end loop;
end;
$$;
-- доступ к комнате: личные чаты (dm:<id1>:<id2>) видят только двое участников
create or replace function public.can_access_room(r text) returns boolean language sql stable as $$
  select r not like 'dm:%' or auth.uid()::text in (split_part(r, ':', 2), split_part(r, ':', 3));
$$;
grant execute on function public.can_access_room(text) to authenticated;
create table if not exists public.dm_rooms (
  room text primary key,
  user_a uuid not null,
  user_b uuid not null,
  created_at timestamptz not null default now()
);
alter table public.dm_rooms enable row level security;
drop policy if exists "read own dm rooms" on public.dm_rooms;
drop policy if exists "create own dm room" on public.dm_rooms;
create policy "read own dm rooms" on public.dm_rooms for select to authenticated
using (auth.uid() in (user_a, user_b));
create policy "create own dm room" on public.dm_rooms for insert to authenticated
with check (
  auth.uid() in (user_a, user_b)
  and split_part(room, ':', 1) = 'dm'
  and split_part(room, ':', 2) in (user_a::text, user_b::text)
  and split_part(room, ':', 3) in (user_a::text, user_b::text)
);
grant select, insert on public.dm_rooms to authenticated;
drop policy if exists "read messages" on public.messages;
drop policy if exists "write messages" on public.messages;
create policy "read messages" on public.messages for select to authenticated
using (public.can_access_room(room));
create policy "write messages" on public.messages for insert to authenticated
with check (auth.uid() = user_id and public.can_access_room(room));
drop policy if exists "read room reads" on public.room_reads;
create policy "read room reads" on public.room_reads for select to authenticated
using (public.can_access_room(room));
drop policy if exists "read typing" on public.room_typing;
create policy "read typing" on public.room_typing for select to authenticated
using (public.can_access_room(room));
do $$
begin
  if to_regclass('public.room_pins') is not null then
    drop policy if exists "read pins" on public.room_pins;
    drop policy if exists "insert pins" on public.room_pins;
    drop policy if exists "update pins" on public.room_pins;
    drop policy if exists "delete pins" on public.room_pins;
    create policy "read pins" on public.room_pins for select to authenticated using (public.can_access_room(room));
    create policy "insert pins" on public.room_pins for insert to authenticated with check (public.can_access_room(room));
    create policy "update pins" on public.room_pins for update to authenticated
    using (public.can_access_room(room)) with check (public.can_access_room(room));
    create policy "delete pins" on public.room_pins for delete to authenticated using (public.can_access_room(room));
  end if;
  if to_regclass('public.polls') is not null then
    drop policy if exists "read polls" on public.polls;
    drop policy if exists "create polls" on public.polls;
    create policy "read polls" on public.polls for select to authenticated using (public.can_access_room(room));
    create policy "create polls" on public.polls for insert to authenticated
    with check (auth.uid() = created_by and public.can_access_room(room));
  end if;
end;
$$;
-- события удаления Realtime не проверяют права, поэтому не отдаём в них текст сообщений
alter table public.messages replica identity default;
create table if not exists public.lesson_notes (
  id bigint generated always as identity primary key,
  group_key text not null,
  lesson_key text not null,
  lesson_date date not null,
  kind text not null default 'note' check (kind in ('note', 'homework')),
  body text not null check (char_length(body) between 1 and 1000),
  author text not null default '',
  user_id uuid not null default auth.uid(),
  created_at timestamptz not null default now()
);
create index if not exists lesson_notes_group_date_idx on public.lesson_notes (group_key, lesson_date);
create index if not exists lesson_notes_key_idx on public.lesson_notes (group_key, lesson_key);
alter table public.lesson_notes add column if not exists due_date date;
alter table public.lesson_notes enable row level security;
drop policy if exists "read lesson notes" on public.lesson_notes;
drop policy if exists "add lesson notes" on public.lesson_notes;
drop policy if exists "delete own lesson notes" on public.lesson_notes;
create policy "read lesson notes" on public.lesson_notes for select to authenticated using (true);
create policy "add lesson notes" on public.lesson_notes for insert to authenticated with check (auth.uid() = user_id);
create policy "delete own lesson notes" on public.lesson_notes for delete to authenticated using (auth.uid() = user_id);
grant select, insert, delete on public.lesson_notes to authenticated;
""".trimIndent()

/** Вход, токены и данные профиля. */
object Session {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("auth", Context.MODE_PRIVATE)

    fun user(c: Context): User? {
        val s = sp(c)
        val id = s.getString("id", null) ?: return null
        return User(id, s.getString("email", "") ?: "", s.getString("name", "") ?: "")
    }

    fun access(c: Context): String = sp(c).getString("access", "") ?: ""
    fun refresh(c: Context): String = sp(c).getString("refresh", "") ?: ""
    fun expires(c: Context): Long = sp(c).getLong("exp", 0L)

    fun saveAuth(c: Context, j: JSONObject) {
        val u = j.optJSONObject("user") ?: return
        val meta = u.optJSONObject("user_metadata")
        val email = u.optString("email")
        val name = (meta?.optString("name") ?: "").ifBlank { email.substringBefore('@') }
        sp(c).edit()
            .putString("id", u.optString("id"))
            .putString("email", email)
            .putString("name", name)
            .putString("access", j.optString("access_token"))
            .putString("refresh", j.optString("refresh_token"))
            .putLong("exp", System.currentTimeMillis() / 1000 + j.optLong("expires_in", 3600L))
            .apply()
    }

    fun setName(c: Context, name: String) {
        sp(c).edit().putString("name", name).apply()
    }

    fun clear(c: Context) {
        sp(c).edit().clear().apply()
    }
}

/** Минимальный клиент Supabase (Auth + REST) без сторонних библиотек. Вызывать не из главного потока. */
object Api {
    fun configured(): Boolean = Settings.serverUrl.isNotBlank() && Settings.serverKey.isNotBlank()

    private fun base(): String = Settings.serverUrl.trim().trimEnd('/')

    private fun call(
        method: String,
        path: String,
        body: String? = null,
        token: String? = null,
        prefer: String? = null
    ): Pair<Int, String> {
        val conn = URL(base() + path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("apikey", Settings.serverKey.trim())
        if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Content-Type", "application/json")
        if (prefer != null) conn.setRequestProperty("Prefer", prefer)
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        return code to text
    }

    private fun errorText(code: Int, text: String): String {
        val raw = runCatching {
            val j = JSONObject(text)
            listOf("msg", "error_description", "message", "hint", "error")
                .map { j.optString(it) }
                .firstOrNull { it.isNotBlank() }
        }.getOrNull() ?: "Ошибка сервера ($code)"
        return when {
            raw.contains("Invalid login credentials", true) -> "Неверная почта или пароль"
            raw.contains("already registered", true) -> "Эта почта уже зарегистрирована"
            raw.contains("Password should be", true) -> "Пароль слишком короткий (минимум 6 символов)"
            raw.contains("Email not confirmed", true) -> "Почта не подтверждена"
            raw.contains("rate limit", true) -> "Слишком много попыток, подождите немного"
            code == 401 || code == 403 -> "Нет доступа ($raw). Проверьте ключ и выполнение SQL"
            code == 404 -> "Таблица не найдена. Выполните SQL из настроек сервера"
            else -> raw
        }
    }

    /** true — вход выполнен сразу; false — нужно подтвердить почту. */
    fun signUp(c: Context, email: String, pass: String, name: String): Result<Boolean> = runCatching {
        val body = JSONObject()
            .put("email", email.trim())
            .put("password", pass)
            .put("data", JSONObject().put("name", name.trim()))
            .toString()
        val (code, text) = call("POST", "/auth/v1/signup", body)
        if (code !in 200..299) throw Exception(errorText(code, text))
        val j = JSONObject(text)
        if (j.has("access_token")) {
            Session.saveAuth(c, j)
            true
        } else {
            false
        }
    }

    fun signIn(c: Context, email: String, pass: String): Result<Boolean> = runCatching {
        val body = JSONObject().put("email", email.trim()).put("password", pass).toString()
        val (code, text) = call("POST", "/auth/v1/token?grant_type=password", body)
        if (code !in 200..299) throw Exception(errorText(code, text))
        Session.saveAuth(c, JSONObject(text))
        true
    }

    private fun token(c: Context): String {
        val access = Session.access(c)
        val now = System.currentTimeMillis() / 1000
        if (access.isNotEmpty() && now < Session.expires(c) - 60) return access
        val r = Session.refresh(c)
        if (r.isEmpty()) throw Exception("Нужно войти заново")
        val (code, text) = call("POST", "/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", r).toString())
        if (code !in 200..299) throw Exception("Сессия истекла, войдите заново")
        Session.saveAuth(c, JSONObject(text))
        return Session.access(c)
    }

    /** Для Realtime: адрес сервера и актуальный токен доступа. */
    fun serverBase(): String = base()
    fun accessToken(c: Context): String = token(c)

    fun updateName(c: Context, name: String): Result<Boolean> = runCatching {
        val body = JSONObject().put("data", JSONObject().put("name", name.trim())).toString()
        val (code, text) = call("PUT", "/auth/v1/user", body, token(c))
        if (code !in 200..299) throw Exception(errorText(code, text))
        Session.setName(c, name.trim())
        true
    }

    /** afterId <= 0: последние 50 сообщений; иначе — только новее afterId. */
    private fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key)

    private fun parseMsg(c: Context, o: JSONObject, sign: Boolean): Msg {
        val storedPath = o.str("media_url")
        val mediaType = o.str("media_type")
        val signed = if (sign && storedPath.isNotBlank()) {
            runCatching { signedMediaUrl(c, storedPath) }.getOrDefault("")
        } else ""
        return Msg(
            o.getLong("id"),
            o.optString("user_id"),
            o.optString("name"),
            o.optString("body"),
            o.optString("created_at"),
            signed,
            mediaType,
            if (o.isNull("reply_to_id")) null else o.optLong("reply_to_id"),
            o.str("reply_to_body"),
            o.optLong("media_duration_ms"),
            storedPath,
            o.optLong("poll_id"),
            editedAt = o.str("edited_at")
        )
    }

    /** Поиск по тексту сообщений комнаты (без учёта регистра), новые сверху. */
    fun searchMessages(c: Context, room: String, query: String): Result<List<Msg>> = runCatching {
        val enc = URLEncoder.encode(room, "UTF-8").replace("+", "%20")
        val esc = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val pat = URLEncoder.encode("*" + esc + "*", "UTF-8").replace("+", "%20")
        val (code, text) = call("GET", "/rest/v1/messages?room=eq.$enc&body=ilike.$pat&order=id.desc&limit=40", null, token(c))
        if (code !in 200..299) throw Exception(errorText(code, text))
        val arr = JSONArray(text)
        (0 until arr.length()).map { parseMsg(c, arr.getJSONObject(it), false) }
    }

    fun fetchMessages(c: Context, room: String, afterId: Long): Result<List<Msg>> = runCatching {
        val enc = URLEncoder.encode(room, "UTF-8").replace("+", "%20")
        val path = if (afterId <= 0L)
            "/rest/v1/messages?room=eq.$enc&order=id.desc&limit=50"
        else
            "/rest/v1/messages?room=eq.$enc&id=gt.$afterId&order=id.asc&limit=100"
        val (code, text) = call("GET", path, null, token(c))
        if (code !in 200..299) throw Exception(errorText(code, text))
        val arr = JSONArray(text)
        val list = (0 until arr.length()).map { parseMsg(c, arr.getJSONObject(it), true) }
        if (afterId <= 0L) list.reversed() else list
    }

    fun sendMessage(
    c: Context,
    room: String,
    name: String,
    body: String,
    mediaPath: String = "",
    mediaType: String = "",
    replyToId: Long? = null,
    replyToBody: String = "",
    durationMs: Long = 0L,
    pollId: Long = 0L
): Result<Boolean> = runCatching {
    val json = JSONObject()
        .put("room", room)
        .put("name", name)
        .put("body", body)
        .put("media_url", if (mediaPath.isBlank()) JSONObject.NULL else mediaPath)
        .put("media_type", if (mediaType.isBlank()) JSONObject.NULL else mediaType)
        .put("reply_to_id", replyToId ?: JSONObject.NULL)
        .put("reply_to_body", if (replyToBody.isBlank()) JSONObject.NULL else replyToBody)
        .apply { if (durationMs > 0L) put("media_duration_ms", durationMs) }
        .apply { if (pollId > 0L) put("poll_id", pollId) }
        .toString()

    val (code, text) = call(
        "POST",
        "/rest/v1/messages",
        json,
        token(c),
        "return=minimal"
    )

    if (code !in 200..299) throw Exception(errorText(code, text))
    true
}

  fun editMessage(
    c: Context,
    id: Long,
    room: String,
    userId: String,
    body: String
): Boolean {
    if (body.isBlank() || body.length > 2000) return false

    val encodedRoom = java.net.URLEncoder.encode(room, "UTF-8")
    val path = "/rest/v1/messages?id=eq.$id&room=eq.$encodedRoom&user_id=eq.$userId"

    // Сначала пробуем с отметкой «изменено»; если колонки edited_at ещё нет — сохраняем без неё.
    val withMark = JSONObject().put("body", body).put("edited_at", java.time.Instant.now().toString()).toString()
    val (code1, _) = call(method = "PATCH", path = path, body = withMark, token = token(c), prefer = "return=minimal")
    if (code1 in 200..299) return true

    val plain = JSONObject().put("body", body).toString()
    val (code2, _) = call(method = "PATCH", path = path, body = plain, token = token(c), prefer = "return=minimal")
    return code2 in 200..299
}

fun deleteMessage(
    c: Context,
    id: Long,
    room: String,
    userId: String
): Boolean {
    val encodedRoom = java.net.URLEncoder.encode(room, "UTF-8")

    val (code, _) = call(
        method = "DELETE",
        path = "/rest/v1/messages?id=eq.$id&room=eq.$encodedRoom&user_id=eq.$userId",
        token = token(c),
        prefer = "return=minimal"
    )

    return code in 200..299
}
    /** Загружает выбранный файл в закрытый bucket chat-media и возвращает путь объекта. */
    fun uploadChatMedia(c: Context, room: String, uri: Uri): Result<Pair<String, String>> = runCatching {
        val mime = c.contentResolver.getType(uri) ?: throw Exception("Не удалось определить тип файла")
        val allowed = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "video/mp4", "video/webm", "video/quicktime")
        if (mime !in allowed) throw Exception("Этот формат не поддерживается: $mime")
        val bytes = c.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw Exception("Не удалось прочитать файл")
        if (bytes.size > 50 * 1024 * 1024) throw Exception("Файл больше 50 МБ")
        val uid = Session.user(c)?.id ?: throw Exception("Сначала войдите в аккаунт")
        val safeRoom = room.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
        val ext = when (mime) {
            "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"
            "video/mp4" -> "mp4"; "video/webm" -> "webm"; else -> "mov"
        }
        val path = "$uid/$safeRoom/${UUID.randomUUID()}.$ext"
        val conn = URL(base() + "/storage/v1/object/chat-media/" + path.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.doOutput = true
        conn.setRequestProperty("apikey", Settings.serverKey.trim())
        conn.setRequestProperty("Authorization", "Bearer ${token(c)}")
        conn.setRequestProperty("Content-Type", mime)
        conn.setRequestProperty("x-upsert", "false")
        conn.outputStream.use { it.write(bytes) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val error = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            throw Exception(errorText(code, error))
        }
        path to mime
    }

    /** Загружает записанное голосовое (.m4a) в chat-media и возвращает путь и тип. */
    fun uploadVoice(c: Context, room: String, file: java.io.File): Result<Pair<String, String>> = runCatching {
        val bytes = file.readBytes()
        if (bytes.size > 50 * 1024 * 1024) throw Exception("Файл больше 50 МБ")
        val uid = Session.user(c)?.id ?: throw Exception("Сначала войдите в аккаунт")
        val safeRoom = room.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
        val mime = "audio/mp4"
        val path = "$uid/$safeRoom/${UUID.randomUUID()}.m4a"
        val conn = URL(base() + "/storage/v1/object/chat-media/" + path.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.doOutput = true
        conn.setRequestProperty("apikey", Settings.serverKey.trim())
        conn.setRequestProperty("Authorization", "Bearer ${token(c)}")
        conn.setRequestProperty("Content-Type", mime)
        conn.setRequestProperty("x-upsert", "false")
        conn.outputStream.use { it.write(bytes) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val error = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 415 || error.contains("mime", ignoreCase = true)) {
                throw Exception("Сервер не принимает голосовые. Выполните VOICE_SETUP.sql в Supabase")
            }
            throw Exception(errorText(code, error))
        }
        path to mime
    }

    private fun signedMediaUrl(c: Context, path: String): String {
        val encoded = path.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val body = JSONObject().put("expiresIn", 3600).toString()
        val (code, text) = call("POST", "/storage/v1/object/sign/chat-media/$encoded", body, token(c))
        if (code !in 200..299) throw Exception(errorText(code, text))
        val signed = JSONObject(text).optString("signedURL")
        if (signed.isBlank()) throw Exception("Supabase не вернул ссылку на вложение")
        return if (signed.startsWith("http")) signed else base() + "/storage/v1" + if (signed.startsWith("/")) signed else "/$signed"
    }

    /** Эмодзи-реакции: у каждого пользователя максимум одна реакция на сообщение. */
    object Reactions {
        /** Все реакции для выбранных сообщений. Вызывать не из главного потока. */
        fun fetch(c: Context, ids: List<Long>): Result<List<Reaction>> = runCatching {
            if (ids.isEmpty()) return@runCatching emptyList()
            val inList = ids.joinToString(",") { it.toString() }
            val path = "/rest/v1/message_reactions?message_id=in.($inList)&select=message_id,emoji,user_id&order=id.asc&limit=2000"
            val (code, text) = call("GET", path, null, token(c))
            if (code !in 200..299) throw Exception(errorText(code, text))
            val arr = JSONArray(text)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Reaction(o.getLong("message_id"), o.getString("emoji"), o.getString("user_id"))
            }
        }

        /** Ставит реакцию; если она уже стоит — снимает. true = реакция теперь стоит. */
        fun toggle(c: Context, messageId: Long, emoji: String): Result<Boolean> = runCatching {
            val uid = Session.user(c)?.id ?: throw Exception("Нужно войти в аккаунт")
            val enc = URLEncoder.encode(emoji, "UTF-8").replace("+", "%20")
            val get = call(
                "GET",
                "/rest/v1/message_reactions?message_id=eq.$messageId&emoji=eq.$enc&user_id=eq.$uid&select=id&limit=1",
                null,
                token(c)
            )
            if (get.first !in 200..299) throw Exception(errorText(get.first, get.second))
            val exists = JSONArray(get.second).length() > 0
            if (exists) {
                val del = call(
                    "DELETE",
                    "/rest/v1/message_reactions?message_id=eq.$messageId&emoji=eq.$enc&user_id=eq.$uid",
                    null,
                    token(c),
                    "return=minimal"
                )
                if (del.first !in 200..299) throw Exception(errorText(del.first, del.second))
                false
            } else {
                call(
                    "DELETE",
                    "/rest/v1/message_reactions?message_id=eq.$messageId&user_id=eq.$uid",
                    null,
                    token(c),
                    "return=minimal"
                )
                val ins = call(
                    "POST",
                    "/rest/v1/message_reactions",
                    JSONObject()
                        .put("message_id", messageId)
                        .put("user_id", uid)
                        .put("emoji", emoji)
                        .toString(),
                    token(c),
                    "return=minimal"
                )
                if (ins.first !in 200..299) throw Exception(errorText(ins.first, ins.second))
                true
            }
        }
    }

    /** Статусы прочтения: до какого сообщения каждый участник дочитал комнату. */
    object Reads {
        /** Все отметки прочтения комнаты. Вызывать не из главного потока. */
        fun fetch(c: Context, room: String): Result<List<RoomRead>> = runCatching {
            val enc = URLEncoder.encode(room, "UTF-8").replace("+", "%20")
            val path = "/rest/v1/room_reads?room=eq.$enc&select=user_id,last_read_id&limit=200"
            val (code, text) = call("GET", path, null, token(c))
            if (code !in 200..299) throw Exception(errorText(code, text))
            val arr = JSONArray(text)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                RoomRead(o.getString("user_id"), o.getLong("last_read_id"))
            }
        }

        /** Отмечает «дочитал до сообщения id» (только вперёд). Вызывать не из главного потока. */
        fun mark(c: Context, room: String, id: Long): Result<Boolean> = runCatching {
            val uid = Session.user(c)?.id ?: throw Exception("Нужно войти в аккаунт")
            val enc = URLEncoder.encode(room, "UTF-8").replace("+", "%20")
            val body = JSONObject()
                .put("room", room)
                .put("user_id", uid)
                .put("last_read_id", id)
                .toString()
            val code = call(
                "POST",
                "/rest/v1/room_reads?on_conflict=room,user_id",
                body,
                token(c),
                "return=minimal,resolution=merge-duplicates"
            ).first
            if (code !in 200..299) throw Exception("mark read failed ($code)")
            true
        }
    }

    /** Статус «печатает…»: строка живёт ~6 секунд на сервере и обновляется, пока человек набирает текст. */
    object Typing {
        /** «Я печатаю». Вызывать не чаще раза в пару секунд. Вызывать не из главного потока. */
        fun ping(c: Context, room: String, name: String): Result<Boolean> = runCatching {
            val uid = Session.user(c)?.id ?: throw Exception("Нужно войти в аккаунт")
            val body = JSONObject()
                .put("room", room)
                .put("user_id", uid)
                .put("name", name)
                .toString()
            val code = call(
                "POST",
                "/rest/v1/room_typing?on_conflict=room,user_id",
                body,
                token(c),
                "return=minimal,resolution=merge-duplicates"
            ).first
            if (code !in 200..299) throw Exception("typing failed ($code)")
            true
        }

        /** «Я перестал печатать» (отправил сообщение, стёр текст или вышел из чата). */
        fun stop(c: Context, room: String): Result<Boolean> = runCatching {
            val uid = Session.user(c)?.id ?: throw Exception("Нужно войти в аккаунт")
            val enc = URLEncoder.encode(room, "UTF-8").replace("+", "%20")
            val code = call(
                "DELETE",
                "/rest/v1/room_typing?room=eq.$enc&user_id=eq.$uid",
                null,
                token(c),
                "return=minimal"
            ).first
            if (code !in 200..299) throw Exception("typing stop failed ($code)")
            true
        }

        /** Кто печатает прямо сейчас (включая меня — фильтруйте по userId). */
        fun fetch(c: Context, room: String): Result<List<Typer>> = runCatching {
            val body = JSONObject().put("p_room", room).toString()
            val (code, text) = call("POST", "/rest/v1/rpc/typing_now", body, token(c))
            if (code !in 200..299) throw Exception(errorText(code, text))
            val arr = JSONArray(text)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Typer(o.getString("user_id"), o.optString("name"))
            }
        }
    }

    /** Профили: аватарка, «о себе», время последнего захода («в сети»). */
    object Profiles {
        private fun encPath(path: String): String =
            path.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

        /** Публичная ссылка на аватарку (бакет avatars открыт на чтение). */
        fun publicUrl(path: String): String = base() + "/storage/v1/object/public/avatars/" + encPath(path)

        /** «Я в сети»: создаёт профиль при первом заходе и обновляет время последнего визита и имя. */
        fun touch(c: Context): Result<Boolean> = runCatching {
            val name = Session.user(c)?.name ?: ""
            val body = JSONObject().put("p_name", name).toString()
            val (code, text) = call("POST", "/rest/v1/rpc/touch_profile", body, token(c))
            if (code !in 200..299) throw Exception(errorText(code, text))
            true
        }

        fun fetchAll(c: Context): Result<List<Profile>> = runCatching {
            val (code, text) = call("POST", "/rest/v1/rpc/chat_profiles", "{}", token(c))
            if (code !in 200..299) throw Exception(errorText(code, text))
            val now = System.currentTimeMillis()
            val arr = JSONArray(text)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Profile(
                    userId = o.getString("user_id"),
                    name = o.optString("name"),
                    avatarPath = if (o.isNull("avatar_path")) "" else o.optString("avatar_path"),
                    bio = o.optString("bio"),
                    secondsAgo = o.optLong("seconds_ago"),
                    fetchedAt = now
                )
            }
        }

        /** Кто что слушает: user_id -> (трек, время обновления в мс). Ошибка, если колонок в базе ещё нет. */
        fun fetchNowPlaying(c: Context): Result<Map<String, Pair<String, Long>>> = runCatching {
            val (code, text) = call(
                "GET", "/rest/v1/profiles?now_playing=not.is.null&select=user_id,now_playing,now_playing_at", null, token(c)
            )
            if (code !in 200..299) throw Exception(errorText(code, text))
            val arr = JSONArray(text)
            val out = HashMap<String, Pair<String, Long>>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val at = if (o.isNull("now_playing_at")) 0L else runCatching {
                    java.time.OffsetDateTime.parse(o.optString("now_playing_at")).toInstant().toEpochMilli()
                }.getOrDefault(0L)
                out[o.getString("user_id")] = o.optString("now_playing") to at
            }
            out
        }

        /** Публикует (или снимает, если null) текущий трек в профиле. */
        fun setNowPlaying(c: Context, track: String?): Result<Boolean> =
            patch(c, JSONObject().put("now_playing", track ?: JSONObject.NULL).put("now_playing_at", java.time.Instant.now().toString()))

        /** Загружает JPEG аватарки в бакет avatars и возвращает путь. */
        fun uploadAvatar(c: Context, jpeg: ByteArray): Result<String> = runCatching {
            if (jpeg.size > 2 * 1024 * 1024) throw Exception("Фото слишком большое")
            val uid = Session.user(c)?.id ?: throw Exception("Сначала войдите в аккаунт")
            val path = "$uid/${UUID.randomUUID()}.jpg"
            val conn = URL(base() + "/storage/v1/object/avatars/" + encPath(path)).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 20000
            conn.readTimeout = 60000
            conn.doOutput = true
            conn.setRequestProperty("apikey", Settings.serverKey.trim())
            conn.setRequestProperty("Authorization", "Bearer ${token(c)}")
            conn.setRequestProperty("Content-Type", "image/jpeg")
            conn.setRequestProperty("x-upsert", "false")
            conn.outputStream.use { it.write(jpeg) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val error = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code == 404 || code == 400 || error.contains("bucket", ignoreCase = true)) {
                    throw Exception("Сервер не готов к аватаркам. Выполните PROFILE_SETUP.sql в Supabase")
                }
                throw Exception(errorText(code, error))
            }
            path
        }

        fun deleteAvatarFile(c: Context, path: String): Result<Boolean> = runCatching {
            val (code, _) = call("DELETE", "/storage/v1/object/avatars/" + encPath(path), null, token(c))
            code in 200..299
        }

        fun setAvatar(c: Context, path: String?): Result<Boolean> =
            patch(c, JSONObject().put("avatar_path", path ?: JSONObject.NULL))

        fun setBio(c: Context, bio: String): Result<Boolean> =
            patch(c, JSONObject().put("bio", bio))

        private fun patch(c: Context, json: JSONObject): Result<Boolean> = runCatching {
            touch(c).getOrThrow() // профиль должен существовать
            val uid = Session.user(c)?.id ?: throw Exception("Сначала войдите в аккаунт")
            val (code, text) = call("PATCH", "/rest/v1/profiles?user_id=eq.$uid", json.toString(), token(c), "return=minimal")
            if (code !in 200..299) throw Exception(errorText(code, text))
            true
        }
    }

    /** Заметки и ДЗ к парам (общие для группы). */
    object Notes {
        private fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")

        private fun noteError(code: Int, text: String): String =
            if (text.contains("lesson_notes")) "Выполните LESSON_NOTES_SETUP.sql в Supabase" else errorText(code, text)

        private fun parse(text: String): List<LessonNote> {
            val arr = JSONArray(text)
            return (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                LessonNote(
                    id = o.getLong("id"),
                    lessonKey = o.getString("lesson_key"),
                    kind = o.optString("kind"),
                    body = o.optString("body"),
                    author = o.optString("author"),
                    userId = o.optString("user_id"),
                    createdAt = o.optString("created_at"),
                    dueDate = if (o.isNull("due_date")) "" else o.optString("due_date")
                )
            }
        }

        private const val COLUMNS = "id,lesson_key,kind,body,author,user_id,created_at"
        private const val COLUMNS_DUE = "$COLUMNS,due_date"

        /** Запрос со сроком сдачи; если колонки due_date в базе ещё нет, повторяет без неё. */
        private fun getNotes(c: Context, path: (String) -> String): List<LessonNote> {
            var (code, text) = call("GET", path(COLUMNS_DUE), null, token(c))
            if (code == 400 && text.contains("due_date")) {
                val r = call("GET", path(COLUMNS), null, token(c))
                code = r.first
                text = r.second
            }
            if (code !in 200..299) throw Exception(noteError(code, text))
            return parse(text)
        }

        fun fetchRange(c: Context, group: String, from: java.time.LocalDate, to: java.time.LocalDate): Result<List<LessonNote>> = runCatching {
            getNotes(c) { cols ->
                "/rest/v1/lesson_notes?group_key=eq.${enc(group)}&lesson_date=gte.$from&lesson_date=lte.$to&select=$cols&order=created_at.asc&limit=1000"
            }
        }

        fun fetchLesson(c: Context, group: String, lessonKey: String): Result<List<LessonNote>> = runCatching {
            getNotes(c) { cols ->
                "/rest/v1/lesson_notes?group_key=eq.${enc(group)}&lesson_key=eq.${enc(lessonKey)}&select=$cols&order=created_at.asc&limit=200"
            }
        }

        fun add(
            c: Context, group: String, lessonKey: String, date: java.time.LocalDate,
            kind: String, body: String, author: String, due: java.time.LocalDate? = null
        ): Result<Boolean> = runCatching {
            val obj = JSONObject()
                .put("group_key", group)
                .put("lesson_key", lessonKey)
                .put("lesson_date", date.toString())
                .put("kind", kind)
                .put("body", body)
                .put("author", author)
            if (due != null) obj.put("due_date", due.toString())
            val (code, text) = call("POST", "/rest/v1/lesson_notes", obj.toString(), token(c), "return=minimal")
            if (code == 400 && text.contains("due_date")) {
                throw Exception("Выполните MIGRATION_2.sql в Supabase, чтобы сохранять срок сдачи")
            }
            if (code !in 200..299) throw Exception(noteError(code, text))
            true
        }

        fun delete(c: Context, id: Long): Result<Boolean> = runCatching {
            val (code, text) = call("DELETE", "/rest/v1/lesson_notes?id=eq.$id", null, token(c), "return=minimal")
            if (code !in 200..299) throw Exception(noteError(code, text))
            true
        }
    }

    /** Личные чаты: запись о комнате нужна, чтобы собеседник увидел чат у себя в списке. */
    object DmRooms {
        fun ensure(c: Context, room: String, me: String, other: String): Result<Boolean> = runCatching {
            val body = JSONObject().put("room", room).put("user_a", me).put("user_b", other).toString()
            val (code, text) = call(
                "POST", "/rest/v1/dm_rooms?on_conflict=room", body, token(c),
                "return=minimal,resolution=ignore-duplicates"
            )
            if (code !in 200..299) throw Exception(errorText(code, text))
            true
        }

        fun fetchRooms(c: Context): Result<List<String>> = runCatching {
            val (code, text) = call("GET", "/rest/v1/dm_rooms?select=room&limit=500", null, token(c))
            if (code !in 200..299) throw Exception(errorText(code, text))
            val arr = JSONArray(text)
            (0 until arr.length()).map { arr.getJSONObject(it).getString("room") }
        }
    }

    /** Опросы: создание, результаты и голосование (повторное нажатие на свой вариант снимает голос). */
    object Polls {
        private fun pollError(code: Int, text: String): String =
            if (text.contains("poll", ignoreCase = true)) "Выполните POLLS_SETUP.sql в Supabase" else errorText(code, text)

        /** Создаёт опрос и отправляет в комнату сообщение с ним. */
        fun create(
            c: Context, room: String, name: String,
            question: String, options: List<String>, multi: Boolean
        ): Result<Boolean> = runCatching {
            val body = JSONObject()
                .put("room", room)
                .put("question", question)
                .put("options", JSONArray(options))
                .put("multi", multi)
                .toString()
            val (code, text) = call("POST", "/rest/v1/polls", body, token(c), "return=representation")
            if (code !in 200..299) throw Exception(pollError(code, text))
            val id = JSONArray(text).getJSONObject(0).getLong("id")
            sendMessage(c, room, name, "📊 $question", pollId = id)
                .getOrElse { throw Exception(pollError(0, it.message.orEmpty())) }
            true
        }

        fun fetch(c: Context, ids: List<Long>): Result<Map<Long, PollData>> = runCatching {
            if (ids.isEmpty()) return@runCatching emptyMap<Long, PollData>()
            val uid = Session.user(c)?.id.orEmpty()
            val tk = token(c)
            val list = ids.distinct().joinToString(",")
            val (code, text) = call("GET", "/rest/v1/polls?id=in.($list)&select=id,question,options,multi", null, tk)
            if (code !in 200..299) throw Exception(pollError(code, text))
            val (code2, text2) = call("GET", "/rest/v1/poll_votes?poll_id=in.($list)&select=poll_id,user_id,option_idx&limit=5000", null, tk)
            if (code2 !in 200..299) throw Exception(pollError(code2, text2))
            val votes = JSONArray(text2)
            val out = HashMap<Long, PollData>()
            val arr = JSONArray(text)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.getLong("id")
                val optsJson = o.getJSONArray("options")
                val options = (0 until optsJson.length()).map { optsJson.getString(it) }
                val counts = IntArray(options.size)
                val voters = HashSet<String>()
                val mine = HashSet<Int>()
                for (j in 0 until votes.length()) {
                    val v = votes.getJSONObject(j)
                    if (v.getLong("poll_id") != id) continue
                    val idx = v.getInt("option_idx")
                    if (idx in counts.indices) counts[idx]++
                    val who = v.getString("user_id")
                    voters.add(who)
                    if (who == uid) mine.add(idx)
                }
                out[id] = PollData(id, o.getString("question"), options, o.optBoolean("multi"), counts.toList(), voters.size, mine)
            }
            out
        }

        fun vote(c: Context, pollId: Long, option: Int): Result<Boolean> = runCatching {
            val body = JSONObject().put("p_poll", pollId).put("p_option", option).toString()
            val (code, text) = call("POST", "/rest/v1/rpc/vote_poll", body, token(c))
            if (code !in 200..299) throw Exception(pollError(code, text))
            true
        }
    }

    /** Закреплённые сообщения комнаты (несколько; закреплять и откреплять может любой участник). */
    object Pins {
        private fun enc(room: String) = URLEncoder.encode(room, "UTF-8").replace("+", "%20")

        private fun pinError(code: Int, text: String): String =
            if (text.contains("room_pins")) "Выполните MIGRATION.sql в Supabase" else errorText(code, text)

        fun fetch(c: Context, room: String): Result<List<Pin>> = runCatching {
            val (code, text) = call(
                "GET", "/rest/v1/room_pins?room=eq.${enc(room)}&select=message_id,author,preview&order=pinned_at.desc&limit=50",
                null, token(c)
            )
            if (code !in 200..299) throw Exception(pinError(code, text))
            val arr = JSONArray(text)
            (0 until arr.length()).map {
                arr.getJSONObject(it).let { o -> Pin(o.getLong("message_id"), o.optString("author"), o.optString("preview")) }
            }
        }

        fun pin(c: Context, room: String, messageId: Long, author: String, preview: String): Result<Boolean> = runCatching {
            val body = JSONObject()
                .put("room", room)
                .put("message_id", messageId)
                .put("author", author)
                .put("preview", preview)
                .toString()
            val (code, text) = call(
                "POST", "/rest/v1/room_pins?on_conflict=room,message_id", body, token(c),
                "return=minimal,resolution=merge-duplicates"
            )
            if (code !in 200..299) throw Exception(pinError(code, text))
            true
        }

        fun unpin(c: Context, room: String, messageId: Long): Result<Boolean> = runCatching {
            val (code, text) = call(
                "DELETE", "/rest/v1/room_pins?room=eq.${enc(room)}&message_id=eq.$messageId", null, token(c), "return=minimal"
            )
            if (code !in 200..299) throw Exception(pinError(code, text))
            true
        }
    }

    /** «Удалить у меня»: чужие сообщения скрываются только для меня, у остальных остаются. */
    object Hidden {
        fun fetch(c: Context, ids: List<Long>): Result<Set<Long>> = runCatching {
            if (ids.isEmpty()) return@runCatching emptySet()
            val inList = ids.joinToString(",") { it.toString() }
            val (code, text) = call(
                "GET", "/rest/v1/message_hidden?message_id=in.($inList)&select=message_id&limit=2000", null, token(c)
            )
            if (code !in 200..299) throw Exception(errorText(code, text))
            val arr = JSONArray(text)
            (0 until arr.length()).map { arr.getJSONObject(it).getLong("message_id") }.toSet()
        }

        fun hide(c: Context, ids: List<Long>): Result<Boolean> = runCatching {
            if (ids.isEmpty()) return@runCatching true
            val arr = JSONArray()
            ids.forEach { arr.put(JSONObject().put("message_id", it)) }
            val (code, text) = call(
                "POST", "/rest/v1/message_hidden?on_conflict=user_id,message_id", arr.toString(), token(c),
                "return=minimal,resolution=ignore-duplicates"
            )
            if (code !in 200..299) {
                throw Exception(if (text.contains("message_hidden")) "Выполните MIGRATION.sql в Supabase" else errorText(code, text))
            }
            true
        }
    }

    /** Счётчики непрочитанных: сообщения других людей новее моей отметки прочтения. */
    object Unread {
        fun counts(c: Context, rooms: List<String>): Result<Map<String, Int>> = runCatching {
            val uid = Session.user(c)?.id ?: throw Exception("Нужно войти в аккаунт")
            val tk = token(c)
            val (code, text) = call(
                "GET", "/rest/v1/room_reads?user_id=eq.$uid&select=room,last_read_id&limit=500", null, tk
            )
            if (code !in 200..299) throw Exception(errorText(code, text))
            val arr = JSONArray(text)
            val lastRead = HashMap<String, Long>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                lastRead[o.getString("room")] = o.getLong("last_read_id")
            }
            val out = LinkedHashMap<String, Int>()
            for (room in rooms) {
                val enc = URLEncoder.encode(room, "UTF-8").replace("+", "%20")
                val after = lastRead[room] ?: 0L
                val (c2, t2) = call(
                    "GET",
                    "/rest/v1/messages?room=eq.$enc&id=gt.$after&user_id=neq.$uid&select=id&limit=100",
                    null, tk
                )
                if (c2 !in 200..299) throw Exception(errorText(c2, t2))
                out[room] = JSONArray(t2).length()
            }
            out
        }
    }
}

/** Эмодзи-реакция: у каждого пользователя максимум одна на сообщение. */
data class Reaction(
    val messageId: Long,
    val emoji: String,
    val userId: String
)

/** Участник, который сейчас печатает. */
data class Typer(
    val userId: String,
    val name: String
)

/** Отметка прочтения: пользователь дочитал комнату до сообщения lastReadId. */
data class RoomRead(
    val userId: String,
    val lastReadId: Long
)

/** Список комнат чата и «прочитанное». */
object Rooms {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("rooms", Context.MODE_PRIVATE)

    fun list(c: Context): List<String> {
        val out = mutableListOf("general")
        val g = Store.group(c).ifBlank { availableGroups(c).firstOrNull() ?: "" }
        if (g.isNotBlank()) out += "group:$g"
        out += (sp(c).getString("custom", "") ?: "").split('\n').filter { it.isNotBlank() }
        out += Dm.rooms(c)
        return out.distinct()
    }

    fun add(c: Context, name: String) {
        val n = name.trim().take(40)
        if (n.isEmpty()) return
        val cur = (sp(c).getString("custom", "") ?: "").split('\n').filter { it.isNotBlank() }
        val room = "room:$n"
        if (room in cur) return
        sp(c).edit().putString("custom", (cur + room).joinToString("\n")).apply()
    }

    fun remove(c: Context, room: String) {
        val cur = (sp(c).getString("custom", "") ?: "").split('\n').filter { it.isNotBlank() && it != room }
        sp(c).edit().putString("custom", cur.joinToString("\n")).apply()
    }

    fun seen(c: Context, room: String): Long = sp(c).getLong("seen_$room", 0L)
    fun setSeen(c: Context, room: String, id: Long) {
        sp(c).edit().putLong("seen_$room", id).apply()
    }

    fun title(room: String): String = when {
        room == "general" -> "🌐 Общий чат"
        room.startsWith("group:") -> "👥 Группа ${room.removePrefix("group:")}"
        room.startsWith("room:") -> "💬 ${room.removePrefix("room:")}"
        room.startsWith("dm:") -> Dm.title(room)
        else -> room
    }
}
