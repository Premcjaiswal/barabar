#!/bin/bash
# Database backups for the production stack. Runs inside the "backup" container.
#
#   backup.sh schedule   wait for 02:30 Indian time each night, then back up (the container's job)
#   backup.sh once       back up now
#
# Each backup is one compressed SQL file in /backups (the "backups" folder beside
# docker-compose.prod.yml on the server). Files older than 30 days are deleted: the Privacy
# page tells users that erased information leaves the backups within 30 days, so do not
# lengthen this without changing that page.
#
# These files hold everybody's data. Copy them off the server regularly, and only to
# somewhere as well protected as the server itself.
set -euo pipefail

KEEP_MINUTES=$((29 * 24 * 60))
DIR=/backups

backup_once() {
    local stamp file
    stamp=$(date -u +%Y%m%d-%H%M%S)
    file="$DIR/barabar-$stamp.sql.gz"
    mkdir -p "$DIR"
    # --single-transaction: a consistent snapshot without locking anybody out.
    # The password comes from MYSQL_PWD, so it never appears in a process list.
    if mysqldump --host=mysql --user=barabar --single-transaction --no-tablespaces \
            --set-gtid-purged=OFF --default-character-set=utf8mb4 barabar | gzip > "$file.partial"; then
        # A dump that ends early would be silently useless; mysqldump writes this line last.
        if gzip -dc "$file.partial" | tail -n 1 | grep -q "Dump completed"; then
            mv "$file.partial" "$file"
            chmod 600 "$file"
            echo "backup: wrote $file ($(du -h "$file" | cut -f1))"
        else
            rm -f "$file.partial"
            echo "backup: FAILED, the dump was incomplete" >&2
            return 1
        fi
    else
        rm -f "$file.partial"
        echo "backup: FAILED, mysqldump reported an error" >&2
        return 1
    fi
    find "$DIR" -maxdepth 1 -name 'barabar-*.sql.gz' -mmin "+$KEEP_MINUTES" -print -delete \
        | sed 's/^/backup: deleted old /'
}

seconds_until_next_run() {
    # 02:30 in India is 21:00 UTC.
    local now target
    now=$(date -u +%s)
    target=$(date -u -d "today 21:00" +%s)
    if [ "$target" -le "$now" ]; then
        target=$(date -u -d "tomorrow 21:00" +%s)
    fi
    echo $((target - now))
}

case "${1:-}" in
    once)
        backup_once
        ;;
    schedule)
        trap 'exit 0' TERM INT
        echo "backup: started; a backup is taken every night at 21:00 UTC (02:30 in India)"
        while :; do
            sleep "$(seconds_until_next_run)" &
            wait $!
            backup_once || true
            # Step past the minute so the same night is not backed up twice.
            sleep 90 &
            wait $!
        done
        ;;
    *)
        echo "usage: backup.sh schedule | once" >&2
        exit 2
        ;;
esac
