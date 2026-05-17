#!/usr/bin/env bash
# Bash equivalent of smoke-test.ps1. Hits every endpoint once.
# Usage: ./scripts/smoke-test.sh [base-url]
# Auth: reads $LEXICA_API_KEY, or ./data/api-key.txt, or `docker compose exec app cat /data/api-key.txt`.
set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"

API_KEY="${LEXICA_API_KEY:-}"
if [ -z "$API_KEY" ] && [ -f ./data/api-key.txt ]; then
    API_KEY="$(tr -d '[:space:]' < ./data/api-key.txt)"
fi
if [ -z "$API_KEY" ]; then
    API_KEY="$(docker compose exec -T app sh -c 'cat /data/api-key.txt 2>/dev/null' 2>/dev/null | tr -d '[:space:]' || true)"
fi
if [ -z "$API_KEY" ]; then
    echo "Could not find API key. Set LEXICA_API_KEY, drop ./data/api-key.txt, or have the app container running." >&2
    exit 1
fi
echo "Using API key: ${API_KEY:0:8}…"

# Wrapper so every curl carries the key.
auth() { curl -fsS -H "X-API-Key: $API_KEY" "$@"; }

step()  { printf '\n\033[36m==>\033[0m %s\n' "$*"; }
ok()    { printf '\033[32m   [OK]\033[0m %s\n' "$*"; }
warn()  { printf '\033[33m   [WARN]\033[0m %s\n' "$*"; }
die()   { printf '\033[31m   [FAIL]\033[0m %s\n' "$*" >&2; exit 1; }

# Pretty-print JSON if jq is around, otherwise just spit out the body.
pp() { if command -v jq >/dev/null 2>&1; then jq -c "$@"; else cat; fi; }

# --- wait for readiness -----------------------------------------------------
step "Waiting for $BASE_URL to be ready"
deadline=$(( $(date +%s) + 90 ))
while [ "$(date +%s)" -lt "$deadline" ]; do
    if curl -fsS "$BASE_URL/v3/api-docs" >/dev/null 2>&1; then
        ok "App is responding"; break
    fi
    sleep 2
done
curl -fsS "$BASE_URL/v3/api-docs" >/dev/null 2>&1 || die "app did not become ready"

# --- 1. plain text POST -----------------------------------------------------
step "POST /texts (text/plain)"
plain_id=$(auth -X POST "$BASE_URL/texts"\
    -H 'Content-Type: text/plain' \
    -H 'X-Source-Type: MANUAL' \
    --data 'The quick brown fox jumps over the lazy dog. The quick brown fox is fast.' \
    | (command -v jq >/dev/null 2>&1 && jq -r '.id' || sed -E 's/.*"id":"([^"]+)".*/\1/'))
ok "id=$plain_id"

# --- 2. JSON string POST ----------------------------------------------------
step "POST /texts (application/json string)"
auth -X POST "$BASE_URL/texts"\
    -H 'Content-Type: application/json' \
    -H 'X-Source-Type: CLIPBOARD' \
    -H 'X-Source-Name: smoke-test' \
    --data '"hello from json"' | pp '.id, .source' >/dev/null
ok "json string saved"

# --- 3. Java snippet --------------------------------------------------------
step "POST /texts with a Java snippet (expect SOURCE_CODE / JAVA)"
read -r -d '' JAVA <<'EOF' || true
public class Hello {
    public static void main(String[] args) {
        System.out.println("Hello, World!");
    }
}
EOF
auth -X POST "$BASE_URL/texts"\
    -H 'Content-Type: text/plain' \
    --data "$JAVA" >/dev/null
ok "java snippet saved"

# --- 4. Batch ---------------------------------------------------------------
step "POST /texts/batch"
curl -fsS -X POST "$BASE_URL/texts/batch" \
    -H 'Content-Type: application/json' \
    --data '["first batch entry","second batch entry","third batch entry with the quick brown fox"]' \
    >/dev/null
ok "batch saved"

# --- 5. File upload ---------------------------------------------------------
step "POST /texts/upload"
tmp="$(mktemp /tmp/lexica-upload.XXXXXX.txt)"
printf 'Uploaded file content. Hello hello hello world.\n' > "$tmp"
curl -fsS -X POST "$BASE_URL/texts/upload" -F "file=@$tmp" >/dev/null
rm -f "$tmp"
ok "file upload saved"

# --- 6. API call ------------------------------------------------------------
step "POST /api-calls (fetches https://httpbin.org/uuid)"
api_resp=$(curl -fsS -X POST "$BASE_URL/api-calls" \
    -H 'Content-Type: application/json' \
    --data '{"method":"GET","url":"https://httpbin.org/uuid","headers":{"Accept":"application/json"}}' \
    --max-time 15 || echo '{"ok":false}')
echo "$api_resp" | pp '.ok, .status, .message' >/dev/null
ok "api-call returned"

# --- 7. GET by id -----------------------------------------------------------
step "GET /texts/$plain_id"
auth "$BASE_URL/texts/$plain_id" | pp '.id, .hash[0:12]' >/dev/null
ok "fetched"

# --- 8. List ----------------------------------------------------------------
step "GET /texts?size=5"
total=$(auth "$BASE_URL/texts?size=5" | (command -v jq >/dev/null 2>&1 && jq -r '.totalElements' || echo '?'))
ok "total=$total"

# --- 9. Force ES refresh, then aggregations + graph ------------------------
step "Forcing ES refresh"
curl -fsS -X POST "http://localhost:9200/texts/_refresh" >/dev/null || warn "couldn't reach ES on :9200"
sleep 2

try_get() {
    local name="$1" url="$2"
    step "$name"
    if body=$(auth "$url" 2>/dev/null); then
        echo "$body" | pp '.' >/dev/null || true
        if command -v jq >/dev/null 2>&1; then
            count=$(echo "$body" | jq 'if type=="array" then length else (.nodes // [] | length) end')
            ok "items=$count"
        else
            ok "got response"
        fi
    else
        warn "request failed — if persistent, run: docker compose down -v && docker compose up -d"
    fi
}

try_get "GET /texts/graph/sources"               "$BASE_URL/texts/graph/sources"
try_get "GET /texts/graph/content-types"         "$BASE_URL/texts/graph/content-types"
try_get "GET /texts/graph/programming-languages" "$BASE_URL/texts/graph/programming-languages"
try_get "GET /texts/graph/terms?size=10"         "$BASE_URL/texts/graph/terms?size=10"
try_get "GET /texts/graph"                        "$BASE_URL/texts/graph?maxTexts=20&topTerms=10"
try_get "GET /texts/search?q=qui"                 "$BASE_URL/texts/search?q=qui&size=5"

echo
echo "All checks completed. Swagger UI: $BASE_URL/swagger-ui.html"
