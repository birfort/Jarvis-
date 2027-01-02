-- Парные комнаты прослушивания. Выполнить в Supabase SQL Editor.
create table if not exists public.listen_rooms (
  id uuid primary key default gen_random_uuid(),
  code text not null unique,
  host_id uuid not null references auth.users(id) on delete cascade,
  name text not null check (char_length(name) between 1 and 60),
  status text not null default 'open' check (status in ('open','closed')),
  auto_accept_suggestions boolean not null default false,
  created_at timestamptz not null default now()
);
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
create index if not exists listen_suggestions_room on public.listen_suggestions(room_id, status);

create or replace function public.listen_is_member(r uuid) returns boolean
language sql stable security definer set search_path = public as
$$ select exists(select 1 from listen_room_members where room_id = r and user_id = auth.uid()) $$;
create or replace function public.listen_is_host(r uuid) returns boolean
language sql stable security definer set search_path = public as
$$ select exists(select 1 from listen_rooms where id = r and host_id = auth.uid()) $$;

alter table public.listen_rooms enable row level security;
alter table public.listen_room_members enable row level security;
alter table public.listen_suggestions enable row level security;

-- комнаты и участники создаются только через RPC
create policy lr_select on public.listen_rooms for select to authenticated
  using (host_id = auth.uid() or public.listen_is_member(id));
create policy lr_update on public.listen_rooms for update to authenticated
  using (host_id = auth.uid()) with check (host_id = auth.uid());
create policy lm_select on public.listen_room_members for select to authenticated
  using (public.listen_is_member(room_id));
create policy lm_delete on public.listen_room_members for delete to authenticated
  using (user_id = auth.uid() or public.listen_is_host(room_id));
create policy ls_select on public.listen_suggestions for select to authenticated
  using (sender_id = auth.uid() or public.listen_is_host(room_id));
create policy ls_insert on public.listen_suggestions for insert to authenticated
  with check (sender_id = auth.uid() and status = 'pending' and public.listen_is_member(room_id)
    and exists(select 1 from public.listen_rooms r where r.id = room_id and r.status = 'open'));
create policy ls_update on public.listen_suggestions for update to authenticated
  using (public.listen_is_host(room_id)) with check (public.listen_is_host(room_id));

create or replace function public.listen_create_room(p_name text, p_display text) returns public.listen_rooms
language plpgsql security definer set search_path = public as $$
declare r listen_rooms;
begin
  if auth.uid() is null then raise exception 'no_session'; end if;
  loop
    begin
      insert into listen_rooms(code, host_id, name)
      values (upper(substr(replace(gen_random_uuid()::text,'-',''),1,8)), auth.uid(), p_name) returning * into r;
      exit;
    exception when unique_violation then null;
    end;
  end loop;
  insert into listen_room_members values (r.id, auth.uid(), 'host', p_display, now());
  return r;
end $$;

create or replace function public.listen_join_room(p_code text, p_display text) returns public.listen_rooms
language plpgsql security definer set search_path = public as $$
declare r listen_rooms;
begin
  if auth.uid() is null then raise exception 'no_session'; end if;
  select * into r from listen_rooms where code = upper(trim(p_code)) and status = 'open';
  if not found then raise exception 'room_not_found'; end if;
  insert into listen_room_members
  values (r.id, auth.uid(), case when r.host_id = auth.uid() then 'host' else 'guest' end, p_display, now())
  on conflict (room_id, user_id) do update set display_name = excluded.display_name;
  return r;
end $$;

create or replace function public.listen_server_now_ms() returns bigint
language sql volatile as $$ select (extract(epoch from clock_timestamp()) * 1000)::bigint $$;

revoke execute on function public.listen_create_room(text,text), public.listen_join_room(text,text) from public, anon;
grant execute on function public.listen_create_room(text,text), public.listen_join_room(text,text),
  public.listen_server_now_ms() to authenticated;

-- Приватный канал Realtime "listen:<room_id>": Broadcast пишет только хост
create or replace function public.listen_topic_access(p_topic text, p_host_only boolean) returns boolean
language sql stable security definer set search_path = public as $$
  select exists(select 1 from listen_room_members m
    where 'listen:' || m.room_id::text = p_topic and m.user_id = auth.uid()
      and (not p_host_only or m.role = 'host'))
$$;
create policy listen_rt_read on realtime.messages for select to authenticated
  using (public.listen_topic_access(realtime.topic(), false));
create policy listen_rt_presence on realtime.messages for insert to authenticated
  with check (extension = 'presence' and public.listen_topic_access(realtime.topic(), false));
create policy listen_rt_broadcast on realtime.messages for insert to authenticated
  with check (extension = 'broadcast' and public.listen_topic_access(realtime.topic(), true));

alter publication supabase_realtime add table public.listen_suggestions, public.listen_rooms;
