\set ON_ERROR_STOP on
-- User A pushes progress and a watchlist entry.
set role authenticated;
set request.jwt.claim.sub = '00000000-0000-0000-0000-00000000000a';
select public.sync_push('[{"collection":"progress","key":"tmdb:movie:1","value":{"position":120},"updated_ms":1000},{"collection":"watchlist","key":"tmdb:tv:2","value":{"title":"X"},"updated_ms":1000}]') as a_pushed;
-- A stale write (older clock) must not overwrite; a newer one must.
select public.sync_push('[{"collection":"progress","key":"tmdb:movie:1","value":{"position":5},"updated_ms":900}]') as stale_accepted;
select public.sync_push('[{"collection":"progress","key":"tmdb:movie:1","value":{"position":300},"updated_ms":2000}]') as newer_accepted;
select value->>'position' as a_position from public.user_data where collection = 'progress';
-- Tombstone
select public.sync_push('[{"collection":"watchlist","key":"tmdb:tv:2","value":null,"deleted":true,"updated_ms":3000}]') as tombstone;
select key, deleted from public.user_data where collection = 'watchlist';

-- User B sees nothing of A's and cannot touch it.
set request.jwt.claim.sub = '00000000-0000-0000-0000-00000000000b';
select count(*) as b_visible_rows from public.user_data;
select public.sync_push('[{"collection":"progress","key":"tmdb:movie:1","value":{"position":9999},"updated_ms":99999}]') as b_pushed;
update public.user_data set value = '{"position":1}' where key = 'tmdb:movie:1';
select count(*) as b_rows from public.user_data;

-- A's row is untouched by B.
set request.jwt.claim.sub = '00000000-0000-0000-0000-00000000000a';
select value->>'position' as a_position_after_b from public.user_data where collection = 'progress';

-- Spoofing user_id on insert is rejected by RLS.
\set ON_ERROR_STOP off
insert into public.user_data (user_id, collection, key, value, updated_ms) values ('00000000-0000-0000-0000-00000000000b', 'x', 'y', '1', 1);
\set ON_ERROR_STOP on

-- Anonymous callers get nothing.
reset role;
set role anon;
\set ON_ERROR_STOP off
select count(*) from public.user_data;
select public.sync_push('[]');
