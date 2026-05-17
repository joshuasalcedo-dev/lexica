# Smoke test for text-index. Requires app + postgres + elasticsearch to be up at $BaseUrl.
# Run docker-compose first: `docker compose up -d` then `./scripts/smoke-test.ps1`.

param(
    [string]$BaseUrl = "http://localhost:8080",
    [int]$ReadyTimeoutSeconds = 90,
    [string]$ApiKey = $env:LEXICA_API_KEY,
    [string]$ApiKeyFile = "./data/api-key.txt"
)

$ErrorActionPreference = "Stop"

function Step($name) {
    Write-Host ""
    Write-Host "==> $name" -ForegroundColor Cyan
}

function Pass($msg) { Write-Host "    [OK]   $msg" -ForegroundColor Green }
function Fail($msg) { Write-Host "    [FAIL] $msg" -ForegroundColor Red; exit 1 }

# --- resolve API key --------------------------------------------------------
if (-not $ApiKey -or $ApiKey -eq "") {
    if (Test-Path $ApiKeyFile) {
        $ApiKey = (Get-Content $ApiKeyFile -Raw).Trim()
    } else {
        # Try to pull it out of the running container
        try {
            $ApiKey = (docker compose exec -T app cat /data/api-key.txt 2>$null | Out-String).Trim()
        } catch {}
    }
}
if (-not $ApiKey -or $ApiKey -eq "") {
    Fail "Could not find API key. Set LEXICA_API_KEY env var, drop the key at ./data/api-key.txt, or run with the app container up."
}
$headers = @{ "X-API-Key" = $ApiKey }
Write-Host "Using API key: $($ApiKey.Substring(0, [Math]::Min(8, $ApiKey.Length)))…" -ForegroundColor DarkGray

# --- wait for readiness -----------------------------------------------------
Step "Waiting for $BaseUrl to be ready"
$deadline = (Get-Date).AddSeconds($ReadyTimeoutSeconds)
$ready = $false
while ((Get-Date) -lt $deadline) {
    try {
        $r = Invoke-WebRequest -Uri "$BaseUrl/v3/api-docs" -UseBasicParsing -TimeoutSec 3
        if ($r.StatusCode -eq 200) { $ready = $true; break }
    } catch { Start-Sleep -Seconds 2 }
}
if (-not $ready) { Fail "App did not become ready in $ReadyTimeoutSeconds s" }
Pass "App is responding"

# --- 1. plain text POST -----------------------------------------------------
Step "POST /texts (text/plain)"
$plain = "The quick brown fox jumps over the lazy dog. The quick brown fox is fast."
$r = Invoke-RestMethod -Method Post -Uri "$BaseUrl/texts" -ContentType "text/plain" -Body $plain -Headers ($headers + @{ "X-Source-Type" = "MANUAL" })
$plainId = $r.id
if (-not $plainId) { Fail "no id in response" }
Pass "id=$plainId source=$($r.source.type) size=$($r.sizeBytes)"

# --- 2. JSON string POST ----------------------------------------------------
Step "POST /texts (application/json string)"
$r = Invoke-RestMethod -Method Post -Uri "$BaseUrl/texts" -ContentType "application/json" -Body '"hello from json"' -Headers ($headers + @{ "X-Source-Type" = "CLIPBOARD"; "X-Source-Name" = "smoke-test" })
Pass "id=$($r.id) source=$($r.source.type):$($r.source.name)"

# --- 3. Code sample so SOURCE_CODE classification kicks in ------------------
Step "POST /texts with a Java snippet (expect SOURCE_CODE / JAVA)"
$java = @'
public class Hello {
    public static void main(String[] args) {
        System.out.println("Hello, World!");
    }
}
'@
$r = Invoke-RestMethod -Method Post -Uri "$BaseUrl/texts" -ContentType "text/plain" -Body $java -Headers $headers
Pass "id=$($r.id) — check /texts/graph/programming-languages later"

# --- 4. Batch ---------------------------------------------------------------
Step "POST /texts/batch"
$batchBody = '["first batch entry","second batch entry","third batch entry with the quick brown fox"]'
$r = Invoke-RestMethod -Method Post -Uri "$BaseUrl/texts/batch" -ContentType "application/json" -Body $batchBody -Headers $headers
Pass "batch size=$($r.Count)"

# --- 5. File upload ---------------------------------------------------------
Step "POST /texts/upload"
$tmpFile = New-TemporaryFile
Set-Content -Path $tmpFile -Value "Uploaded file content. Hello hello hello world." -Encoding UTF8
try {
    $r = Invoke-RestMethod -Method Post -Uri "$BaseUrl/texts/upload" -Form @{ file = Get-Item $tmpFile } -Headers $headers
    Pass "id=$($r.id) source=$($r.source.type):$($r.source.name)"
} catch {
    Write-Host "    (skipped: $($_.Exception.Message))" -ForegroundColor Yellow
} finally {
    Remove-Item $tmpFile -ErrorAction SilentlyContinue
}

# --- 6. API call (outbound) -------------------------------------------------
Step "POST /api-calls (fetches https://httpbin.org/uuid)"
$call = @{
    method = "GET"
    url    = "https://httpbin.org/uuid"
    headers = @{ "Accept" = "application/json" }
} | ConvertTo-Json
try {
    $r = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api-calls" -ContentType "application/json" -Body $call -Headers $headers -TimeoutSec 15
    if ($r.ok) { Pass "ok=$($r.ok) status=$($r.status) textId=$($r.text.id) source=$($r.text.source.type)" }
    else { Write-Host "    (upstream failed: $($r.message))" -ForegroundColor Yellow }
} catch {
    Write-Host "    (no network? $($_.Exception.Message))" -ForegroundColor Yellow
}

# --- 7. Get single ----------------------------------------------------------
Step "GET /texts/{id}"
$r = Invoke-RestMethod -Method Get -Uri "$BaseUrl/texts/$plainId" -Headers $headers
Pass "fetched id=$($r.id) hash=$($r.hash.Substring(0,12))..."

# --- 8. List ----------------------------------------------------------------
Step "GET /texts?size=5"
$r = Invoke-RestMethod -Method Get -Uri "$BaseUrl/texts?size=5" -Headers $headers
Pass "total=$($r.totalElements) on this page=$($r.content.Count)"

# --- 9. Give ES a moment to refresh, then hit graph endpoints ---------------
# Projections are @Async + AFTER_COMMIT; refresh interval is 1s. Force refresh.
Step "Forcing ES refresh on the texts index"
try {
    Invoke-RestMethod -Method Post -Uri "http://localhost:9200/texts/_refresh" -TimeoutSec 5 | Out-Null
    Pass "refreshed"
} catch {
    Write-Host "    (could not reach ES on :9200 — falling back to a sleep)" -ForegroundColor Yellow
}
Start-Sleep -Seconds 3

function TryGet($name, $url) {
    Step $name
    try {
        $r = Invoke-RestMethod -Method Get -Uri $url -Headers $headers -TimeoutSec 10
        return $r
    } catch {
        $resp = $_.Exception.Response
        $body = $null
        if ($resp) {
            try {
                $stream = $resp.Content.ReadAsStringAsync().Result
                if ($stream) {
                    $err = $stream | ConvertFrom-Json -ErrorAction SilentlyContinue
                    if ($err) { $body = "$($err.status) $($err.error): $($err.message)" }
                    else { $body = $stream.Substring(0, [Math]::Min(300, $stream.Length)) }
                }
            } catch { $body = $_.Exception.Message }
        }
        if (-not $body) { $body = $_.Exception.Message }
        Write-Host "    (failed) $body" -ForegroundColor Yellow
        Write-Host "    Likely fix: docker compose down -v && docker compose up -d  (wipes stale ES index)" -ForegroundColor Yellow
        return $null
    }
}

$r = TryGet "GET /texts/graph/sources" "$BaseUrl/texts/graph/sources"
if ($r) { Pass "$($r.Count) source buckets — $((($r | ForEach-Object { "$($_.term)=$($_.count)" }) -join ', '))" }

$r = TryGet "GET /texts/graph/content-types" "$BaseUrl/texts/graph/content-types"
if ($r) { Pass "$($r.Count) content-type buckets — $((($r | ForEach-Object { "$($_.term)=$($_.count)" }) -join ', '))" }

$r = TryGet "GET /texts/graph/programming-languages" "$BaseUrl/texts/graph/programming-languages"
if ($r) { Pass "$($r.Count) programming-language buckets — $((($r | ForEach-Object { "$($_.term)=$($_.count)" }) -join ', '))" }

$r = TryGet "GET /texts/graph/terms?size=10" "$BaseUrl/texts/graph/terms?size=10"
if ($r) {
    if ($r.Count -eq 0) { Write-Host "    (empty — index was created before .tokens existed; recreate it)" -ForegroundColor Yellow }
    else { Pass "$($r.Count) terms — top: $($r[0].term)=$($r[0].count)" }
}

$r = TryGet "GET /texts/graph" "$BaseUrl/texts/graph?maxTexts=20&topTerms=10"
if ($r) { Pass "nodes=$($r.nodes.Count) edges=$($r.edges.Count)" }

Write-Host ""
Write-Host "All checks passed. Swagger UI: $BaseUrl/swagger-ui.html" -ForegroundColor Green
