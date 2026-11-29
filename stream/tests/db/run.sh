#!/usr/bin/env bash
# Applies the Supabase migration to a throwaway local PostgreSQL and checks RLS + LWW.
set -euo pipefail
BIN=$(ls -d /usr/lib/postgresql/*/bin | tail -1)
DIR=$(mktemp -d)
chown postgres "$DIR" 2>/dev/null || true
as_pg() { if [ "$(id -u)" = 0 ]; then su postgres -c "$*"; else bash -c "$*"; fi; }
as_pg "$BIN/initdb -D $DIR/data -A trust -U postgres >/dev/null"
as_pg "$BIN/pg_ctl -D $DIR/data -o '-p 55432 -k $DIR' -l $DIR/log start >/dev/null"
trap 'as_pg "$BIN/pg_ctl -D $DIR/data stop -m fast >/dev/null"; rm -rf "$DIR"' EXIT
cd "$(dirname "$0")"
PSQL="psql -h $DIR -p 55432 -U postgres -d postgres -X -q -A -t"
$PSQL -v ON_ERROR_STOP=1 -f supabase-stub.sql
$PSQL -v ON_ERROR_STOP=1 -f ../../supabase/migrations/0001_user_data.sql
$PSQL -f rls-test.sql 2>&1
