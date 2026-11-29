#!/usr/bin/env bash
# Upgrade and restore check. Starts BASE_REF on an empty Postgres and creates the admin, backs the
# database up and restores it the way docs/user/README.md says, then starts this checkout on the
# restored copy and expects the admin to still exist. It fails when this checkout edited a changeset
# BASE_REF already ran, which tests can't catch because they start from an empty database.
#
# Usage: scripts/upgrade_check.sh [BASE_REF]   (default: origin/main)
set -euo pipefail
# Job control puts each backend run in its own process group, so cleanup stops only what this script started.
set -m

BASE_REF="${1:-origin/main}"
REPO_ROOT="$(git -C "$(dirname "${BASH_SOURCE[0]}")" rev-parse --show-toplevel)"

# Same image as compose.yaml and TestcontainersConfiguration.
POSTGRES_IMAGE=postgres:18-alpine
DB_NAME=continuarr
RESTORED_DB_NAME=continuarr_restored
DB_USER=continuarr
DB_PASSWORD=upgrade-check
# Off the ports verify-continuarr uses, so both can run on one machine.
APP_PORT=18080
APP_URL="http://localhost:$APP_PORT"
START_TIMEOUT_SECONDS=600
STOP_TIMEOUT_SECONDS=30
POSTGRES_READY_TIMEOUT_SECONDS=60
ADMIN_USERNAME=admin
ADMIN_PASSWORD=upgrade-check-password
HTTP_NO_CONTENT=204

work="$(mktemp -d)"
container="continuarr-upgrade-check-$$"

die() { echo "upgrade_check: $*" >&2; exit 1; }
finish() {
	[[ -z "${gradle_pid:-}" ]] || stop_app
	docker rm -f "$container" >/dev/null 2>&1 || true
	git -C "$REPO_ROOT" worktree remove --force "$work/base" >/dev/null 2>&1 || true
	rm -rf "$work"
}
trap finish EXIT

psql_in() { docker exec -i "$container" "$@"; }

start_postgres() {
	docker run -d --name "$container" -e POSTGRES_DB="$DB_NAME" -e POSTGRES_USER="$DB_USER" \
		-e POSTGRES_PASSWORD="$DB_PASSWORD" -p 127.0.0.1::5432 "$POSTGRES_IMAGE" >/dev/null
	local deadline=$((SECONDS + POSTGRES_READY_TIMEOUT_SECONDS))
	until psql_in pg_isready -q -U "$DB_USER" -d "$DB_NAME"; do
		((SECONDS < deadline)) || die "Postgres was not ready after ${POSTGRES_READY_TIMEOUT_SECONDS}s"
		sleep 1
	done
	db_port="$(docker port "$container" 5432/tcp | head -n 1 | awk -F: '{ print $NF }')"
}

port_owner() { lsof -nP -tiTCP:"$APP_PORT" -sTCP:LISTEN 2>/dev/null | head -n 1 || true; }

# Stops the process group start_app launched, then force-kills it if it outlives the timeout.
stop_app() {
	kill -TERM -- "-$gradle_pid" 2>/dev/null || true
	local deadline=$((SECONDS + STOP_TIMEOUT_SECONDS))
	while kill -0 -- "-$gradle_pid" 2>/dev/null && ((SECONDS < deadline)); do sleep 1; done
	kill -KILL -- "-$gradle_pid" 2>/dev/null || true
	wait "$gradle_pid" 2>/dev/null || true
	gradle_pid=
}

# Starts the backend in $1 against database $2, and waits until health is UP or the app exits.
start_app() {
	local dir="$1" db="$2" log="$work/$3.log"
	# A listener we didn't start would answer the health probe and get killed by cleanup.
	[[ -z "$(port_owner)" ]] || die "port $APP_PORT is in use by pid $(port_owner); stop it and rerun"
	echo "Starting $3 on database $db (log: $log)"
	# --no-daemon keeps the app JVM in this process group instead of under a shared Gradle daemon.
	(cd "$dir/backend" &&
		SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:$db_port/$db" \
			SPRING_DATASOURCE_USERNAME="$DB_USER" SPRING_DATASOURCE_PASSWORD="$DB_PASSWORD" SERVER_PORT="$APP_PORT" \
			./gradlew bootRun --no-daemon --console=plain >"$log" 2>&1) &
	gradle_pid=$!
	local deadline=$((SECONDS + START_TIMEOUT_SECONDS))
	until curl -sf "$APP_URL/actuator/health" 2>/dev/null | grep -q '"status":"UP"'; do
		if ! kill -0 "$gradle_pid" 2>/dev/null || ((SECONDS >= deadline)); then
			# Liquibase names an edited changeset on the line after "changesets check sum".
			grep -m 1 -A 1 'changesets check sum' "$log" >&2 || tail -n 40 "$log" >&2
			cp "$log" "$REPO_ROOT/build/upgrade-check-$3.log" 2>/dev/null || true
			die "$3 did not start on database $db; see the lines above"
		fi
		sleep 2
	done
	app_log="$log"
}

create_admin() {
	local token jar="$work/cookies.txt" status
	token="$(grep -o 'using setup token [0-9a-f]*' "$app_log" | tail -n 1 | awk '{ print $4 }')"
	[[ -n "$token" ]] || die "no setup token in the base build's log"
	curl -sf -o /dev/null -c "$jar" "$APP_URL/api/csrf"
	status="$(curl -s -o /dev/null -w '%{http_code}' -b "$jar" -H "X-XSRF-TOKEN: $(awk '$6 == "XSRF-TOKEN" { print $7 }' "$jar")" \
		-H 'Content-Type: application/json' \
		-d "{\"token\":\"$token\",\"username\":\"$ADMIN_USERNAME\",\"password\":\"$ADMIN_PASSWORD\"}" "$APP_URL/api/setup")"
	[[ "$status" == "$HTTP_NO_CONTENT" ]] || die "POST /api/setup on the base build answered $status"
}

mkdir -p "$REPO_ROOT/build"
command -v docker >/dev/null && docker info >/dev/null 2>&1 || die "Docker is not running"
git -C "$REPO_ROOT" worktree add --quiet --detach "$work/base" "$BASE_REF"
echo "Base $BASE_REF is $(git -C "$work/base" rev-parse --short HEAD); this checkout is $(git -C "$REPO_ROOT" rev-parse --short HEAD)"
start_postgres

start_app "$work/base" "$DB_NAME" base
create_admin
stop_app

echo "Backing up $DB_NAME and restoring it as $RESTORED_DB_NAME"
psql_in pg_dump -U "$DB_USER" -Fc "$DB_NAME" >"$work/backup.dump"
psql_in createdb -U "$DB_USER" "$RESTORED_DB_NAME"
psql_in pg_restore -U "$DB_USER" -d "$RESTORED_DB_NAME" --no-owner <"$work/backup.dump"

start_app "$REPO_ROOT" "$RESTORED_DB_NAME" head
setup_status="$(curl -sf "$APP_URL/api/setup")"
stop_app
[[ "$setup_status" == *'"required":false'* ]] || die "the restored database lost the admin; GET /api/setup answered $setup_status"
echo "ok    this checkout started on a restored backup of $BASE_REF's database, and the admin survived"
