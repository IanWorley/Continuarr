#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
FEATURES_DIR="$(dirname "$SCRIPT_DIR")/features"
REPO_ROOT="$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel)"

STATE_HOME="${CONTINUARR_VERIFY_HOME:-$HOME/.local/state/continuarr-verify}"
RUN_DIR="$STATE_HOME/run"
TOOLS_DIR="$STATE_HOME/tools"
EVIDENCE_ROOT="$STATE_HOME/evidence"

BACKEND_PORT=8080
FRONTEND_PORT=5173
BACKEND_URL="http://localhost:$BACKEND_PORT"
FRONTEND_URL="http://localhost:$FRONTEND_PORT"

PLAYWRIGHT_CORE_VERSION=1.64.1
BACKEND_COLD_START_TIMEOUT_SECONDS=600
FRONTEND_READY_TIMEOUT_SECONDS=120
STOP_TIMEOUT_SECONDS=30
PROBE_TIMEOUT_SECONDS=5
CONTAINER_REAP_TIMEOUT_SECONDS=30
HTTP_NO_CONTENT=204
HOOKS_PATH=.githooks

die() { echo "control.sh: $*" >&2; exit 1; }
port_owner() { lsof -nP -tiTCP:"$1" -sTCP:LISTEN 2>/dev/null | head -n 1 || true; }
is_alive() { [[ -n "$1" ]] && kill -0 "$1" 2>/dev/null; }
read_state() { cat "$RUN_DIR/$1" 2>/dev/null || true; }
started_at() { ps -o lstart= -p "$1" 2>/dev/null || true; }
record_pid() { echo "$2" >"$RUN_DIR/$1.pid"; started_at "$2" >"$RUN_DIR/$1.started"; }
# A PID only counts as ours while its start time matches the launch, so a reused PID is never killed.
is_ours() {
	local pid
	pid="$(read_state "$1.pid")"
	is_alive "$pid" && [[ "$(started_at "$pid")" == "$(read_state "$1.started")" ]]
}

# True when the process recorded as $1 is still the one this run started and it listens on port $2.
owns_port() { [[ "$(port_owner "$2")" == "$(read_state "$1.pid")" ]] && is_ours "$1"; }

wait_for() {
	local timeout="$1" pid="$2" what="$3"
	shift 3
	local deadline=$((SECONDS + timeout))
	until "$@" >/dev/null 2>&1; do
		is_alive "$pid" || die "$what exited before it was ready; see its log in $(read_state evidence-dir)"
		((SECONDS < deadline)) || die "$what was not ready after ${timeout}s"
		sleep 2
	done
}

backend_ready() {
	curl -sf --max-time "$PROBE_TIMEOUT_SECONDS" "$BACKEND_URL/actuator/health" | grep -q '"status":"UP"' &&
		curl -sf --max-time "$PROBE_TIMEOUT_SECONDS" "$BACKEND_URL/api/setup" | grep -q '"required"'
}

frontend_ready() {
	curl -sf --max-time "$PROBE_TIMEOUT_SECONDS" "$FRONTEND_URL/" | grep -q 'id="root"' &&
		curl -sf --max-time "$PROBE_TIMEOUT_SECONDS" "$FRONTEND_URL/api/setup" | grep -q '"required"'
}

containers_connected_to() {
	local port
	for port in $(lsof -nP -a -p "$1" -iTCP -sTCP:ESTABLISHED 2>/dev/null | awk 'NR > 1 {
		split($9, ends, "->"); n = split(ends[2], hp, ":"); host = substr(ends[2], 1, length(ends[2]) - length(hp[n]) - 1)
		if (host == "127.0.0.1" || host == "[::1]") print hp[n]
	}' | sort -u); do
		docker ps --filter label=org.testcontainers=true --format '{{.ID}} {{.Ports}}' | awk -v mapping=":$port->" 'index($0, mapping) { print $1 }'
	done | sort -u
}

launch() {
	mkdir -p "$STATE_HOME"
	mkdir "$RUN_DIR" 2>/dev/null || die "an instance is already recorded in $RUN_DIR; run doctor, or cleanup first"
	refuse() { rm -rf "$RUN_DIR"; die "$@"; }
	local tool
	for tool in lsof curl docker node npm; do
		command -v "$tool" >/dev/null || refuse "$tool is not on PATH; launch needs it"
	done
	local port
	for port in "$BACKEND_PORT" "$FRONTEND_PORT"; do
		[[ -z "$(port_owner "$port")" ]] || refuse "port $port is in use by pid $(port_owner "$port"); this run will not drive an instance it did not start"
	done
	docker info >/dev/null 2>&1 || refuse "Docker is not running; bootTestRun needs it for Postgres"

	local run_id evidence_dir
	run_id="$(date -u +%Y%m%dT%H%M%SZ)"
	evidence_dir="$EVIDENCE_ROOT/$run_id"
	mkdir -p "$evidence_dir"
	echo "$run_id" >"$RUN_DIR/run-id"
	echo "$evidence_dir" >"$RUN_DIR/evidence-dir"
	echo "$REPO_ROOT" >"$RUN_DIR/repo-root"
	git -C "$REPO_ROOT" rev-parse HEAD >"$RUN_DIR/revision"

	# Install before the backend starts, so a Node or npm too old for the lock file fails with nothing running.
	echo "Installing frontend dependencies (log: $evidence_dir/npm-ci.log)"
	(cd "$REPO_ROOT/frontend" && npm ci >"$evidence_dir/npm-ci.log" 2>&1) ||
		refuse "npm ci failed with node $(node --version 2>/dev/null || echo unknown), and frontend/.nvmrc pins $(cat "$REPO_ROOT/frontend/.nvmrc"); see $evidence_dir/npm-ci.log"

	echo "Starting the backend (log: $evidence_dir/backend.log)"
	(cd "$REPO_ROOT/backend" || exit 1
		setsid nohup ./gradlew bootTestRun --console=plain >"$evidence_dir/backend.log" 2>&1 &
		echo $! >"$RUN_DIR/backend-gradle.pid")
	record_pid backend-gradle "$(read_state backend-gradle.pid)"
	wait_for "$BACKEND_COLD_START_TIMEOUT_SECONDS" "$(read_state backend-gradle.pid)" backend backend_ready
	record_pid backend-app "$(port_owner "$BACKEND_PORT")"
	containers_connected_to "$(read_state backend-app.pid)" >"$RUN_DIR/containers"

	echo "Starting the frontend (log: $evidence_dir/frontend.log)"
	(cd "$REPO_ROOT/frontend" || exit 1
		setsid nohup npm run dev -- --port "$FRONTEND_PORT" --strictPort >"$evidence_dir/frontend.log" 2>&1 &
		echo $! >"$RUN_DIR/frontend-npm.pid")
	record_pid frontend-npm "$(read_state frontend-npm.pid)"
	wait_for "$FRONTEND_READY_TIMEOUT_SECONDS" "$(read_state frontend-npm.pid)" frontend frontend_ready
	record_pid frontend-app "$(port_owner "$FRONTEND_PORT")"

	echo "Ready: $FRONTEND_URL (run $run_id, evidence in $evidence_dir)"
}

doctor() {
	[[ -d "$RUN_DIR" ]] || die "no instance recorded; run launch"
	local failures=0
	check() {
		if "${@:2}" >/dev/null 2>&1; then echo "ok    $1"; else echo "FAIL  $1"; failures=$((failures + 1)); fi
	}
	same_checkout() { [[ "$(read_state repo-root)" == "$REPO_ROOT" ]]; }
	same_revision() { [[ "$(read_state revision)" == "$(git -C "$REPO_ROOT" rev-parse HEAD)" ]]; }

	echo "run $(read_state run-id), evidence in $(read_state evidence-dir)"
	check "backend pid $(read_state backend-app.pid) owns port $BACKEND_PORT" owns_port backend-app "$BACKEND_PORT"
	check "frontend pid $(read_state frontend-app.pid) owns port $FRONTEND_PORT" owns_port frontend-app "$FRONTEND_PORT"
	check "backend health is UP and /api/setup answers" backend_ready
	check "frontend serves the SPA and proxies /api" frontend_ready
	check "launched from this checkout ($REPO_ROOT)" same_checkout
	check "HEAD is the launched revision $(read_state revision)" same_revision
	echo "info  setup status: $(curl -sf --max-time "$PROBE_TIMEOUT_SECONDS" "$FRONTEND_URL/api/setup" || echo unreachable)"
	echo "info  node $(node --version), frontend/.nvmrc pins $(cat "$REPO_ROOT/frontend/.nvmrc")"
	echo "info  git hooks: $(git -C "$REPO_ROOT" config core.hooksPath || echo "off; run git config core.hooksPath $HOOKS_PATH")"
	((failures == 0)) || die "$failures check(s) failed"
}

token() {
	local evidence_dir
	evidence_dir="$(read_state evidence-dir)"
	[[ -n "$evidence_dir" ]] || die "no instance recorded; run launch"
	grep -o 'using setup token [0-9a-f]*' "$evidence_dir/backend.log" | tail -n 1 | awk '{ print $4 }' | grep . ||
		die "no setup token in the backend log; an admin already exists"
}

ensure_playwright() {
	[[ -f "$TOOLS_DIR/node_modules/playwright-core/package.json" ]] &&
		grep -q "\"version\": \"$PLAYWRIGHT_CORE_VERSION\"" "$TOOLS_DIR/node_modules/playwright-core/package.json" && return
	mkdir -p "$TOOLS_DIR"
	npm install --prefix "$TOOLS_DIR" --no-audit --no-fund "playwright-core@$PLAYWRIGHT_CORE_VERSION" >/dev/null
}

drive() {
	local journey="${1:-}" record="${2:-}"
	local script="$SCRIPT_DIR/journeys/$journey.mjs"
	[[ -n "$journey" && -f "$script" && ( -z "$record" || "$record" == --record ) ]] ||
		die "usage: control.sh drive <journey> [--record]; journeys: $(ls "$SCRIPT_DIR/journeys" | sed 's/\.mjs$//' | tr '\n' ' ')"
	doctor >/dev/null
	ensure_playwright
	# Video needs Playwright's own ffmpeg, which it skips downloading once present.
	[[ -z "$record" ]] || node "$TOOLS_DIR/node_modules/playwright-core/cli.js" install ffmpeg >/dev/null
	CONTINUARR_VERIFY_RECORD="${record:+1}" \
		CONTINUARR_VERIFY_TOOLS="$TOOLS_DIR" \
		CONTINUARR_VERIFY_RUN_DIR="$RUN_DIR" \
		CONTINUARR_VERIFY_EVIDENCE="$(read_state evidence-dir)/$journey-$(date -u +%H%M%S)" \
		CONTINUARR_FRONTEND_URL="$FRONTEND_URL" \
		CONTINUARR_BACKEND_URL="$BACKEND_URL" \
		CONTINUARR_SETUP_TOKEN="$(token 2>/dev/null || true)" \
		node "$script"
}

json_field() { node -e 'process.stdout.write(String(require(process.argv[1])[process.argv[2]]))' "$1" "$2"; }
csrf_token() { awk '$6 == "XSRF-TOKEN" { print $7 }' "$RUN_DIR/cookies.txt"; }

# Signs in as the admin that the first-run-setup journey created, and keeps the session for request.
login() {
	doctor >/dev/null
	local credentials="$RUN_DIR/admin-credentials.json" jar="$RUN_DIR/cookies.txt" status
	[[ -f "$credentials" ]] || die "no admin recorded for this run; run drive first-run-setup first"
	rm -f "$jar"
	curl -sf -o /dev/null -c "$jar" "$BACKEND_URL/api/csrf" || die "GET /api/csrf failed"
	status="$(curl -s -o /dev/null -w '%{http_code}' -b "$jar" -c "$jar" -H "X-XSRF-TOKEN: $(csrf_token)" \
		--data-urlencode "username=$(json_field "$credentials" username)" \
		--data-urlencode "password=$(json_field "$credentials" password)" "$BACKEND_URL/api/login")"
	[[ "$status" == "$HTTP_NO_CONTENT" ]] || die "POST /api/login answered $status"
	echo "Signed in as $(json_field "$credentials" username)"
}

# Sends one request with the login session and the CSRF header, and keeps the exchange as evidence.
request() {
	local method="${1:-}" path="${2:-}" contains="" data=""
	[[ -n "$method" && "$path" == /* ]] || die "usage: control.sh request METHOD /path [--data <json>] [--contains <text>]"
	shift 2
	while (($#)); do
		case "$1" in
			--contains) contains="${2:-}"; shift 2 ;;
			--data) data="${2:-}"; shift 2 ;;
			*) die "unknown request option $1" ;;
		esac
	done
	[[ -f "$RUN_DIR/cookies.txt" ]] || die "no session; run login first"
	local evidence_dir evidence status args count
	evidence_dir="$(read_state evidence-dir)"
	# Numbered, since several requests can land in the same second.
	count="$(find "$evidence_dir" -maxdepth 1 -name 'request-*.txt' | wc -l | tr -d ' ')"
	evidence="$evidence_dir/request-$(printf '%03d' "$((count + 1))")-$method.txt"
	args=(-s -o "$evidence.body" -w '%{http_code}' -X "$method" -b "$RUN_DIR/cookies.txt" -c "$RUN_DIR/cookies.txt"
		-H "X-XSRF-TOKEN: $(csrf_token)")
	[[ -z "$data" ]] || args+=(-H 'Content-Type: application/json' --data "$data")
	status="$(curl "${args[@]}" "$BACKEND_URL$path")"
	{ echo "$method $path -> $status"; cat "$evidence.body"; echo; } >"$evidence"
	rm -f "$evidence.body"
	cat "$evidence"
	[[ -z "$contains" ]] || grep -qF -- "$contains" "$evidence" || die "$method $path did not contain $contains"
}

# Proves the running backend is healthy and was launched from the expected commit.
health() {
	[[ "${1:-}" == --sha && -n "${2:-}" ]] || die "usage: control.sh health --sha <sha>"
	local expected launched
	expected="$(git -C "$REPO_ROOT" rev-parse --verify --quiet "$2^{commit}")" || die "$2 is not a commit in this checkout"
	launched="$(read_state revision)"
	[[ -n "$launched" ]] || die "no instance recorded; run launch"
	owns_port backend-app "$BACKEND_PORT" || die "the backend on port $BACKEND_PORT is not the one this run launched; run doctor"
	backend_ready || die "backend health is not UP"
	[[ "$launched" == "$expected" ]] || die "the running backend was launched at $launched, not $expected"
	echo "ok    backend UP at $launched"
}

map() {
	case "${1:-}" in
		--check) python3 "$SCRIPT_DIR/map_check.py" ;;
		"") ls "$FEATURES_DIR" | sed 's/\.md$//' | grep -v '^README$' ;;
		*) [[ -f "$FEATURES_DIR/$1.md" ]] || die "no feature $1; run map for the list"; cat "$FEATURES_DIR/$1.md" ;;
	esac
}

stop_process() {
	is_ours "$1" || return 0
	local pid
	pid="$(read_state "$1.pid")"
	kill "$pid" 2>/dev/null || true
	local deadline=$((SECONDS + STOP_TIMEOUT_SECONDS))
	while is_ours "$1" && ((SECONDS < deadline)); do sleep 1; done
	is_ours "$1" && kill -9 "$pid" 2>/dev/null || true
}

cleanup() {
	[[ -d "$RUN_DIR" ]] || { echo "nothing to clean up"; return; }
	local evidence_dir process id
	evidence_dir="$(read_state evidence-dir)"
	for process in frontend-app frontend-npm backend-app backend-gradle; do
		stop_process "$process"
	done
	# Testcontainers' reaper removes them once the app exits; force only the ones this run recorded.
	local deadline=$((SECONDS + CONTAINER_REAP_TIMEOUT_SECONDS))
	for id in $(read_state containers); do
		while [[ -n "$(docker ps -q --filter "id=$id")" ]] && ((SECONDS < deadline)); do sleep 1; done
		[[ -z "$(docker ps -q --filter "id=$id")" ]] || docker rm -f "$id" >/dev/null
	done
	rm -rf "$RUN_DIR"
	echo "Stopped. Evidence kept in $evidence_dir"
}

case "${1:-}" in
	launch) launch ;;
	doctor) doctor ;;
	token) token ;;
	drive) drive "${2:-}" "${3:-}" ;;
	login) login ;;
	request) shift; request "$@" ;;
	health) health "${2:-}" "${3:-}" ;;
	map) map "${2:-}" ;;
	cleanup) cleanup ;;
	*) die "usage: control.sh launch | doctor | token | drive <journey> [--record] | login | request METHOD /path [--data <json>] [--contains <text>] | health --sha <sha> | map [<feature> | --check] | cleanup" ;;
esac
