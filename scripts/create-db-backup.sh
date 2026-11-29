#!/usr/bin/env bash
set -euo pipefail
umask 077

if [[ $# != 1 ]]; then
  printf 'Usage: bash scripts/create-db-backup.sh <output.dump.age>\n' >&2
  exit 2
fi

: "${BACKUP_DATABASE_URL:?Set the direct PostgreSQL backup connection}"
: "${BACKUP_AGE_RECIPIENT:?Set the public age recipient}"
if [[ ! "$BACKUP_AGE_RECIPIENT" =~ ^age1[0-9a-z]+$ ]]; then
  printf 'Use a native age public recipient.\n' >&2
  exit 2
fi

output=$1
partial=$(mktemp "${output}.part.XXXXXX")
trap 'rm -f -- "$partial"' EXIT

PGCONNECT_TIMEOUT=10 \
  pg_dump --dbname "$BACKUP_DATABASE_URL" --format=custom --no-password --lock-wait-timeout=10s |
  age --encrypt --recipient "$BACKUP_AGE_RECIPIENT" > "$partial"

test -s "$partial"
mv -- "$partial" "$output"
