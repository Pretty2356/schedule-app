-- Выполнить один раз в Supabase Dashboard -> SQL Editor.
-- Создаёт поля для вложений и закрытое хранилище chat-media.
alter table public.messages add column if not exists media_url text;
alter table public.messages add column if not exists media_type text;

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'chat-media', 'chat-media', false, 52428800,
  array['image/jpeg','image/png','image/webp','image/gif','video/mp4','video/webm','video/quicktime']
)
on conflict (id) do update
set public = false,
    file_size_limit = 52428800,
    allowed_mime_types = excluded.allowed_mime_types;

drop policy if exists "chat media upload own folder" on storage.objects;
drop policy if exists "chat media read authenticated" on storage.objects;
create policy "chat media upload own folder"
on storage.objects for insert to authenticated
with check (
  bucket_id = 'chat-media'
  and (storage.foldername(name))[1] = auth.uid()::text
);
create policy "chat media read authenticated"
on storage.objects for select to authenticated
using (bucket_id = 'chat-media');
