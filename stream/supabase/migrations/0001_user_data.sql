-- OpenStream: per-user synchronised library and settings.
--
-- One generic table holds every synced record: (collection, key) -> JSON value,
-- with a client-side modification time for last-writer-wins merging and a
-- server-side sync cursor. Row-level security restricts every row to its owner.
-- Apply with the Supabase SQL editor or `supabase db push`.

create table if not exists public.user_data (
  user_id    uuid        not null default auth.uid() references auth.users (id) on delete cascade,
  collection text        not null check (char_length(collection) between 1 and 40),
  key        text        not null check (char_length(key) between 1 and 512),
  value      jsonb,
  deleted    boolean     not null default false,
  -- Client clock (ms since epoch) of the last edit: decides conflicts.
  updated_ms bigint      not null,
  -- Server clock of the last accepted write: the pull cursor.
  synced_at  timestamptz not null default now(),
  primary key (user_id, collection, key)
);

create index if not exists user_data_sync_idx on public.user_data (user_id, synced_at);

alter table public.user_data enable row level security;

drop policy if exists "own rows: select" on public.user_data;
drop policy if exists "own rows: insert" on public.user_data;
drop policy if exists "own rows: update" on public.user_data;
drop policy if exists "own rows: delete" on public.user_data;
create policy "own rows: select" on public.user_data for select to authenticated using (user_id = auth.uid());
create policy "own rows: insert" on public.user_data for insert to authenticated with check (user_id = auth.uid());
create policy "own rows: update" on public.user_data for update to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "own rows: delete" on public.user_data for delete to authenticated using (user_id = auth.uid());

revoke all on public.user_data from anon;
grant select, insert, update, delete on public.user_data to authenticated;

-- Push a batch with last-writer-wins: a row only replaces the stored one when its
-- client timestamp is newer, so an offline device that comes back late can never
-- overwrite fresher progress from another device. Runs as the caller (RLS applies).
create or replace function public.sync_push(rows jsonb)
returns integer
language plpgsql
security invoker
set search_path = public
as $$
declare
  accepted integer := 0;
  r jsonb;
  n integer;
begin
  if auth.uid() is null then
    raise exception 'not authenticated' using errcode = '28000';
  end if;
  if jsonb_typeof(rows) <> 'array' or jsonb_array_length(rows) > 500 then
    raise exception 'rows must be an array of at most 500 items';
  end if;
  for r in select * from jsonb_array_elements(rows) loop
    insert into public.user_data as d (user_id, collection, key, value, deleted, updated_ms, synced_at)
    values (auth.uid(), r->>'collection', r->>'key', r->'value', coalesce((r->>'deleted')::boolean, false), (r->>'updated_ms')::bigint, clock_timestamp())
    on conflict (user_id, collection, key) do update
      set value = excluded.value,
          deleted = excluded.deleted,
          updated_ms = excluded.updated_ms,
          -- clock_timestamp(), not now(): every row gets a distinct cursor value even
          -- within one batch, so paged pulls can never skip rows at a page boundary.
          synced_at = clock_timestamp()
      where d.updated_ms < excluded.updated_ms;
    get diagnostics n = row_count;
    accepted := accepted + n;
  end loop;
  return accepted;
end;
$$;

revoke all on function public.sync_push(jsonb) from public, anon;
grant execute on function public.sync_push(jsonb) to authenticated;
