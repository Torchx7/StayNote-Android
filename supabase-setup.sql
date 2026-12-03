-- StayNote shared notes: paste this whole file into Supabase > SQL Editor and press Run.
-- It is safe to run more than once.
--
-- How it keeps notes private: the two tables below have row level security turned ON
-- and NO policies, so nobody can read or list them directly. The app can only use the
-- functions underneath, and every function needs the long share code. Nobody can
-- browse all notes.

create table if not exists public.staynote_notes (
  code text primary key check (char_length(code) >= 10),
  data jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);

create table if not exists public.staynote_atts (
  code text not null check (char_length(code) >= 10),
  id text not null,
  data jsonb not null default '{}'::jsonb,
  v bigint not null default 1,
  primary key (code, id)
);

alter table public.staynote_notes enable row level security;
alter table public.staynote_atts enable row level security;
revoke all on public.staynote_notes from anon, authenticated;
revoke all on public.staynote_atts from anon, authenticated;

create or replace function public.sn_note_get(p_code text) returns jsonb
language plpgsql security definer set search_path = public as $$
declare r jsonb;
begin
  if p_code is null or char_length(p_code) < 10 then raise exception 'bad code'; end if;
  select data into r from public.staynote_notes where code = p_code;
  return r;
end $$;

create or replace function public.sn_note_set(p_code text, p_data jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  if p_code is null or char_length(p_code) < 10 then raise exception 'bad code'; end if;
  insert into public.staynote_notes(code, data) values (p_code, p_data)
  on conflict (code) do update set data = excluded.data, updated_at = now();
end $$;

create or replace function public.sn_note_update(p_code text, p_data jsonb) returns boolean
language plpgsql security definer set search_path = public as $$
begin
  if p_code is null or char_length(p_code) < 10 then raise exception 'bad code'; end if;
  update public.staynote_notes set data = data || p_data, updated_at = now() where code = p_code;
  return found;
end $$;

create or replace function public.sn_note_delete(p_code text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if p_code is null or char_length(p_code) < 10 then raise exception 'bad code'; end if;
  delete from public.staynote_atts where code = p_code;
  delete from public.staynote_notes where code = p_code;
end $$;

create or replace function public.sn_att_index(p_code text) returns jsonb
language plpgsql security definer set search_path = public as $$
declare r jsonb;
begin
  if p_code is null or char_length(p_code) < 10 then raise exception 'bad code'; end if;
  select coalesce(jsonb_agg(jsonb_build_object('id', id, 'v', v)), '[]'::jsonb)
    into r from public.staynote_atts where code = p_code;
  return r;
end $$;

create or replace function public.sn_att_get(p_code text, p_id text) returns jsonb
language plpgsql security definer set search_path = public as $$
declare r jsonb;
begin
  if p_code is null or char_length(p_code) < 10 then raise exception 'bad code'; end if;
  select data into r from public.staynote_atts where code = p_code and id = p_id;
  return r;
end $$;

create or replace function public.sn_att_set(p_code text, p_id text, p_data jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  if p_code is null or char_length(p_code) < 10 then raise exception 'bad code'; end if;
  insert into public.staynote_atts(code, id, data, v) values (p_code, p_id, p_data, 1)
  on conflict (code, id) do update set data = excluded.data, v = public.staynote_atts.v + 1;
end $$;

create or replace function public.sn_att_update(p_code text, p_id text, p_data jsonb) returns boolean
language plpgsql security definer set search_path = public as $$
begin
  if p_code is null or char_length(p_code) < 10 then raise exception 'bad code'; end if;
  update public.staynote_atts set data = data || p_data, v = v + 1 where code = p_code and id = p_id;
  return found;
end $$;

create or replace function public.sn_att_delete(p_code text, p_id text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if p_code is null or char_length(p_code) < 10 then raise exception 'bad code'; end if;
  delete from public.staynote_atts where code = p_code and id = p_id;
end $$;

revoke all on function public.sn_note_get(text), public.sn_note_set(text, jsonb), public.sn_note_update(text, jsonb),
  public.sn_note_delete(text), public.sn_att_index(text), public.sn_att_get(text, text),
  public.sn_att_set(text, text, jsonb), public.sn_att_update(text, text, jsonb), public.sn_att_delete(text, text) from public;
grant execute on function public.sn_note_get(text), public.sn_note_set(text, jsonb), public.sn_note_update(text, jsonb),
  public.sn_note_delete(text), public.sn_att_index(text), public.sn_att_get(text, text),
  public.sn_att_set(text, text, jsonb), public.sn_att_update(text, text, jsonb), public.sn_att_delete(text, text)
  to anon, authenticated;
