#!/usr/bin/env bash
set -euo pipefail
umask 077
while true; do
  day=$(date -u +%F)
  file="/backups/headup-$day.dump.age"
  if [[ ! -s "$file" ]]; then
    pg_dump --no-owner --no-acl --format=custom | age -r "$BACKUP_RECIPIENT" -o "$file.tmp"
    test -s "$file.tmp"
    mv "$file.tmp" "$file"
    find /backups -maxdepth 1 -type f -name 'headup-????-??-??.dump.age' -mtime +14 -delete
    echo "Backup completed $day"
  fi
  sleep 3600
done
