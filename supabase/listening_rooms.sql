-- Парные/групповые комнаты прослушивания (Birfort 11.5.0). Выполнить в Supabase SQL Editor.
create table if not exists public.listen_rooms (
  id uuid primary key default gen_random_uuid(),
  code text not null unique,
  host_id uuid not null references auth.users(id) on delete cascade,
  name text not null check (char_length(name) between 1 and 60),
  status text not null default 'open' check (status in ('open','closed')),
  auto_accept_suggestions boolean not null default false,
  max_members int default 3 check (max_members is null or max_members between 2 and 100),
  created_at timestamptz not null default now()
);
alter table public.listen_rooms
  add column if not exists max_members int default 3
  check (max_members is null or max_members between 2 and 100);

create table if not exists public.listen_room_members (
  room_id uuid not null references public.listen_rooms(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  role text not null check (role in ('host','guest')),
  display_name text not null,
  joined_at timestamptz not null default now(),
  primary key (room_id, user_id)
);

create table if not exists public.listen_suggestions (
  id uuid primary key default gen_random_uuid(),
  room_id uuid not null references public.listen_rooms(id) on delete cascade,
  sender_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  type text not null check (type in ('track','collection')),
  payload jsonb not null check (pg_column_size(payload) < 200000),
  status text not null default 'pending' check (status in ('pending','accepted','rejected')),
  created_at timestamptz not null default now()
);

create index if not exists listen_rooms_host_id_idx on public.listen_rooms(host_id);
create index if not exists listen_room_members_user_id_idx on public.listen_room_members(user_id);
create index if not exists listen_suggestions_room on public.listen_suggestions(room_id, status);
create index if not exists listen_suggestions_sender_id_idx on public.listen_suggestions(sender_id);

create or replace function public.listen_is_member(r uuid) returns boolean
language sql stable security definer set search_path = public as
$$ select exists(select 1 from public.listen_room_members where room_id = r and user_id = (select auth.uid())) $$;

create or replace function public.listen_is_host(r uuid) returns boolean
language sql stable security definer set search_path = public as
$$ select exists(select 1 from public.listen_rooms where id = r and host_id = (select auth.uid())) $$;

create or replace function public.listen_guard_room_update() returns trigger
language plpgsql set search_path = public as $$
begin
  if new.id is distinct from old.id
     or new.code is distinct from old.code
     or new.host_id is distinct from old.host_id
     or new.created_at is distinct from old.created_at then
    raise exception 'immutable_room_field';
  end if;
  return new;
end $$;
drop trigger if exists trg_listen_guard_room_update on public.listen_rooms;
create trigger trg_listen_guard_room_update
  before update on public.listen_rooms
  for each row execute function public.listen_guard_room_update();

create or replace function public.listen_guard_suggestion_update() returns trigger
language plpgsql set search_path = public as $$
begin
  if new.id is distinct from old.id
     or new.room_id is distinct from old.room_id
     or new.sender_id is distinct from old.sender_id
     or new.type is distinct from old.type
     or new.payload is distinct from old.payload
     or new.created_at is distinct from old.created_at then
    raise exception 'immutable_suggestion_field';
  end if;
  return new;
end $$;
drop trigger if exists trg_listen_guard_suggestion_update on public.listen_suggestions;
create trigger trg_listen_guard_suggestion_update
  before update on public.listen_suggestions
  for each row execute function public.listen_guard_suggestion_update();

alter table public.listen_rooms enable row level security;
alter table public.listen_room_members enable row level security;
alter table public.listen_suggestions enable row level security;

drop policy if exists lr_select on public.listen_rooms;
create policy lr_select on public.listen_rooms for select to authenticated
  using (host_id = (select auth.uid()) or public.listen_is_member(id));

drop policy if exists lr_update on public.listen_rooms;
create policy lr_update on public.listen_rooms for update to authenticated
  using (host_id = (select auth.uid())) with check (host_id = (select auth.uid()));

drop policy if exists lm_select on public.listen_room_members;
create policy lm_select on public.listen_room_members for select to authenticated
  using (public.listen_is_member(room_id));

drop policy if exists lm_delete on public.listen_room_members;
create policy lm_delete on public.listen_room_members for delete to authenticated
  using (user_id = (select auth.uid()) or public.listen_is_host(room_id));

drop policy if exists ls_select on public.listen_suggestions;
create policy ls_select on public.listen_suggestions for select to authenticated
  using (sender_id = (select auth.uid()) or public.listen_is_host(room_id));

drop policy if exists ls_insert on public.listen_suggestions;
create policy ls_insert on public.listen_suggestions for insert to authenticated
  with check (sender_id = (select auth.uid()) and status = 'pending' and public.listen_is_member(room_id)
    and exists(select 1 from public.listen_rooms r where r.id = room_id and r.status = 'open'));

drop policy if exists ls_update on public.listen_suggestions;
create policy ls_update on public.listen_suggestions for update to authenticated
  using (public.listen_is_host(room_id)) with check (public.listen_is_host(room_id));

drop function if exists public.listen_create_room(text, text);
create or replace function public.listen_create_room(
  p_name text,
  p_display text,
  p_max_members int default 3
) returns public.listen_rooms
language plpgsql security definer set search_path = public as $$
declare
  r public.listen_rooms;
  v_name text := btrim(coalesce(p_name, ''));
  v_display text := left(btrim(coalesce(p_display, '')), 40);
begin
  if (select auth.uid()) is null then raise exception 'no_session'; end if;
  if char_length(v_name) not between 1 and 60 then raise exception 'bad_room_name'; end if;
  if char_length(v_display) < 1 then raise exception 'bad_display_name'; end if;
  if p_max_members is not null and p_max_members not between 2 and 100 then
    raise exception 'bad_max_members';
  end if;
  loop
    begin
      insert into public.listen_rooms(code, host_id, name, max_members)
      values (upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 8)), (select auth.uid()), v_name, p_max_members)
      returning * into r;
      exit;
    exception when unique_violation then null;
    end;
  end loop;
  insert into public.listen_room_members values (r.id, (select auth.uid()), 'host', v_display, now());
  return r;
end $$;

create or replace function public.listen_join_room(p_code text, p_display text) returns public.listen_rooms
language plpgsql security definer set search_path = public as $$
declare
  r public.listen_rooms;
  v_display text := left(btrim(coalesce(p_display, '')), 40);
  v_already boolean;
begin
  if (select auth.uid()) is null then raise exception 'no_session'; end if;
  if char_length(v_display) < 1 then raise exception 'bad_display_name'; end if;
  select * into r from public.listen_rooms
    where code = upper(trim(coalesce(p_code, ''))) and status = 'open'
    for update;
  if not found then raise exception 'room_not_found'; end if;
  v_already := exists(
    select 1 from public.listen_room_members where room_id = r.id and user_id = (select auth.uid())
  );
  if not v_already and r.max_members is not null
     and (select count(*) from public.listen_room_members where room_id = r.id) >= r.max_members then
    raise exception 'room_full';
  end if;
  insert into public.listen_room_members
  values (r.id, (select auth.uid()), case when r.host_id = (select auth.uid()) then 'host' else 'guest' end, v_display, now())
  on conflict (room_id, user_id) do update set display_name = excluded.display_name;
  return r;
end $$;

create or replace function public.listen_server_now_ms() returns bigint
language sql volatile as $$ select (extract(epoch from clock_timestamp()) * 1000)::bigint $$;

revoke execute on function public.listen_create_room(text, text, int), public.listen_join_room(text, text) from public, anon;
grant execute on function public.listen_create_room(text, text, int), public.listen_join_room(text, text),
  public.listen_server_now_ms() to authenticated;

create or replace function public.listen_topic_access(p_topic text, p_host_only boolean) returns boolean
language sql stable security definer set search_path = public as $$
  select exists(select 1 from public.listen_room_members m
    where 'listen:' || m.room_id::text = p_topic and m.user_id = (select auth.uid())
      and (not p_host_only or m.role = 'host'))
$$;

drop policy if exists listen_rt_read on realtime.messages;
create policy listen_rt_read on realtime.messages for select to authenticated
  using (public.listen_topic_access(realtime.topic(), false));

drop policy if exists listen_rt_presence on realtime.messages;
create policy listen_rt_presence on realtime.messages for insert to authenticated
  with check (extension = 'presence' and public.listen_topic_access(realtime.topic(), false));

drop policy if exists listen_rt_broadcast on realtime.messages;
create policy listen_rt_broadcast on realtime.messages for insert to authenticated
  with check (extension = 'broadcast' and public.listen_topic_access(realtime.topic(), true));

do $$
declare t text;
begin
  foreach t in array array['listen_suggestions', 'listen_rooms'] loop
    if not exists (
      select 1 from pg_publication_tables
      where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = t
    ) then
      execute format('alter publication supabase_realtime add table public.%I', t);
    end if;
  end loop;
end $$;

notify pgrst, 'reload schema';
