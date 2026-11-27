#!/bin/bash
# Restores a backup made by deploy/backup.sh. Run on the server, from the folder that holds
# docker-compose.prod.yml and .env.
#
#   deploy/restore.sh check   backups/barabar-20261127-210000.sql.gz
#       Restores into a scratch database, compares it with the live one table by table, and
#       removes the scratch database again. The live data is not touched. Do this now and
#       then: a backup nobody has restored is only a hope.
#
#   deploy/restore.sh replace backups/barabar-20261127-210000.sql.gz
#       Replaces the live database with the backup. Everything recorded since the backup was
#       taken is lost. The backend is stopped while it runs.
set -euo pipefail

mode="${1:-}"
file="${2:-}"
# MSYS_NO_PATHCONV: Git Bash on Windows would otherwise rewrite the Linux paths handed to containers.
compose() { MSYS_NO_PATHCONV=1 docker compose -f docker-compose.prod.yml "$@"; }

if [ -z "$file" ] || { [ "$mode" != "check" ] && [ "$mode" != "replace" ]; }; then
    echo "usage: deploy/restore.sh check|replace <backup file>" >&2
    exit 2
fi
# The backup files belong to the backup container (they are readable by root only), so they
# are read through it. Only the file's name matters; it is looked for in the backups folder.
name=$(basename "$file")
in_backup() {
    compose exec -T backup "$@"
}
if ! in_backup test -s "/backups/$name"; then
    echo "restore: there is no backup named $name in the backups folder" >&2
    exit 1
fi
if ! in_backup gzip -t "/backups/$name"; then
    echo "restore: $name is not a complete gzip file" >&2
    exit 1
fi

# Runs SQL as root inside the MySQL container. The root password is read there, from the
# container's own environment, so it is never written on a command line here.
mysql_root() {
    compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql --user=root --batch --skip-column-names "$@"' sh "$@"
}

load_into() {
    in_backup gzip -dc "/backups/$name" | mysql_root --default-character-set=utf8mb4 "$1"
}

# Exact row counts for every table of a database, one "table count" line each.
row_counts() {
    local db="$1" table
    for table in $(mysql_root -e "SELECT table_name FROM information_schema.tables WHERE table_schema = '$db' AND table_type = 'BASE TABLE' ORDER BY table_name"); do
        echo "$table $(mysql_root -e "SELECT COUNT(*) FROM \`$db\`.\`$table\`")"
    done
}

if [ "$mode" = "check" ]; then
    scratch=barabar_restore_check
    mysql_root -e "DROP DATABASE IF EXISTS $scratch; CREATE DATABASE $scratch CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci"
    trap 'mysql_root -e "DROP DATABASE IF EXISTS $scratch" || true' EXIT
    echo "restore: loading $name into the scratch database $scratch"
    load_into "$scratch"

    restored=$(row_counts "$scratch")
    live=$(row_counts barabar)
    tables=$(echo "$restored" | wc -l)
    echo "restore: the backup restored $tables tables"
    echo
    printf '%-30s %12s %12s\n' "table" "in backup" "live now"
    join -a1 -a2 -e '-' -o '0,1.2,2.2' <(echo "$restored") <(echo "$live") \
        | while read -r table a b; do printf '%-30s %12s %12s\n' "$table" "$a" "$b"; done
    echo
    migrations=$(mysql_root -e "SELECT COUNT(*) FROM $scratch.flyway_schema_history WHERE success = 1")
    users=$(mysql_root -e "SELECT COUNT(*) FROM $scratch.users")
    if [ "$tables" -lt 13 ] || [ "$migrations" -lt 1 ]; then
        echo "restore: CHECK FAILED, the backup does not hold the whole schema" >&2
        exit 1
    fi
    echo "restore: CHECK PASSED. The backup restores cleanly: $tables tables, $migrations migrations, $users user rows."
    echo "restore: 'live now' may be ahead of 'in backup' by whatever has happened since the backup was taken."
    exit 0
fi

echo "This replaces the LIVE database with $name."
echo "Everything recorded since that backup was taken will be lost."
read -r -p "Type the word replace to go on: " answer
if [ "$answer" != "replace" ]; then
    echo "restore: stopped, nothing was changed"
    exit 1
fi

echo "restore: taking a safety backup of the current data first"
compose exec -T backup /bin/bash /usr/local/bin/backup.sh once
echo "restore: stopping the backend"
compose stop backend
mysql_root -e "DROP DATABASE barabar; CREATE DATABASE barabar CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci"
load_into barabar
echo "restore: starting the backend"
compose start backend
echo "restore: done. Check https://\$DOMAIN/actuator/health and sign in to confirm."
