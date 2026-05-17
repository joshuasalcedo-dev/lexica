#!/usr/bin/env bash
# Bring text-index up on a fresh Ubuntu box.
#
# Usage:
#   git clone <repo> && cd text-index
#   ./scripts/deploy.sh           # build + start + wait for health
#   ./scripts/deploy.sh --no-build # skip rebuild (e.g. after a config tweak)
#   ./scripts/deploy.sh --pull    # docker compose pull then up (when you push to a registry later)

set -euo pipefail

NO_BUILD=0
PULL=0
RESET=0
NO_CACHE=0
for arg in "$@"; do
    case "$arg" in
        --no-build) NO_BUILD=1 ;;
        --pull)     PULL=1 ;;
        --reset)    RESET=1; NO_CACHE=1 ;;   # full wipe + rebuild
        --no-cache) NO_CACHE=1 ;;
        -h|--help)
            sed -n '2,12p' "$0"
            exit 0
            ;;
        *) echo "unknown arg: $arg" >&2; exit 1 ;;
    esac
done

cd "$(dirname "$0")/.."

info()  { printf '\033[36m==>\033[0m %s\n' "$*"; }
ok()    { printf '\033[32m   [OK]\033[0m %s\n' "$*"; }
warn()  { printf '\033[33m   [WARN]\033[0m %s\n' "$*"; }
die()   { printf '\033[31m   [FAIL]\033[0m %s\n' "$*" >&2; exit 1; }

# --- prerequisites ----------------------------------------------------------
info "Checking prerequisites"
command -v docker >/dev/null 2>&1 || die "docker not installed. Install with: curl -fsSL https://get.docker.com | sh"
docker compose version >/dev/null 2>&1 || die "docker compose v2 not available. On Ubuntu 22.04+ use: apt-get install docker-compose-plugin"
ok "docker $(docker --version | awk '{print $3}' | tr -d ,) / $(docker compose version --short)"

# --- ES needs a higher vm.max_map_count ------------------------------------
info "Tuning vm.max_map_count for Elasticsearch"
current="$(sysctl -n vm.max_map_count 2>/dev/null || echo 0)"
if [ "$current" -lt 262144 ]; then
    if [ "$(id -u)" -ne 0 ]; then
        warn "vm.max_map_count is $current; need >= 262144. Run with sudo or apply manually:"
        echo "      sudo sysctl -w vm.max_map_count=262144"
        echo "      echo 'vm.max_map_count=262144' | sudo tee /etc/sysctl.d/99-elasticsearch.conf"
        die "rerun as root, or after applying the two commands above"
    fi
    sysctl -w vm.max_map_count=262144 >/dev/null
    echo 'vm.max_map_count=262144' > /etc/sysctl.d/99-elasticsearch.conf
    ok "set vm.max_map_count=262144 (persisted to /etc/sysctl.d/99-elasticsearch.conf)"
else
    ok "vm.max_map_count=$current"
fi

# --- bring up the stack -----------------------------------------------------
if [ "$RESET" -eq 1 ]; then
    info "Reset requested — bringing the stack down and wiping volumes"
    docker compose down -v || true
    ok "stack down, volumes wiped"
fi

if [ "$PULL" -eq 1 ]; then
    info "Pulling images"
    docker compose pull
fi

if [ "$NO_BUILD" -eq 0 ] && [ "$PULL" -eq 0 ]; then
    if [ "$NO_CACHE" -eq 1 ]; then
        info "Building app image (--no-cache, this is slow)"
        docker compose build --no-cache app
    else
        info "Building app image"
        docker compose build app
    fi
    ok "image built"
fi

info "Starting the stack"
docker compose up -d
ok "containers started"

# --- wait for app to be ready ----------------------------------------------
info "Waiting for app to be ready on :8080 (up to 180s)"
deadline=$(( $(date +%s) + 180 ))
ready=0
while [ "$(date +%s)" -lt "$deadline" ]; do
    if curl -fsS http://localhost:8080/v3/api-docs >/dev/null 2>&1; then
        ready=1
        break
    fi
    sleep 3
done
if [ "$ready" -ne 1 ]; then
    docker compose logs --tail=50 app
    die "app did not become ready in 180s"
fi
ok "app is responding"

# --- summary ----------------------------------------------------------------
host="$(hostname -I 2>/dev/null | awk '{print $1}')"
[ -z "${host:-}" ] && host=localhost

api_key="$(docker compose exec -T app sh -c 'cat /data/api-key.txt 2>/dev/null' 2>/dev/null | tr -d '[:space:]' || true)"

echo
echo "Lexica is up:"
echo "  API:        http://$host:8080"
echo "  Swagger:    http://$host:8080/swagger-ui.html"
echo "  ES (debug): http://$host:9200"
if [ -n "$api_key" ]; then
    echo "  API key:    $api_key"
    echo "              (pass as 'X-API-Key: <key>' header, or '?apiKey=<key>' for WebSocket clients)"
fi
echo
echo "Logs:    docker compose logs -f app"
echo "Stop:    docker compose down"
echo "Reset:   docker compose down -v   # wipes Postgres + ES + API key"
echo "Verify:  ./scripts/smoke-test.sh"
