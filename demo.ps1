# ReconIQ demo. See demo.md.
#   .\demo.ps1 start    start everything
#   .\demo.ps1 send     send four sample payments
#   .\demo.ps1 anomaly  send one matched but very large payment, and have Phase 6 score it
#   .\demo.ps1 status   show services, matches and cases
#   .\demo.ps1 stop     stop everything (data is kept)
param([ValidateSet("start", "send", "anomaly", "status", "stop")][string]$Do = "status")

Set-Location $PSScriptRoot
$files = "docker-compose.yml", "ai-service/docker-compose.ai-service.yml", "docker-compose.phase7.yml",
         "docker-compose.keycloak.yml", "docker-compose.phase8.yml", "docker-compose.demo.yml"
$env:COMPOSE_FILE = $files -join ";"

function Invoke-Sql($sql) { docker exec reconiq-postgres psql -U reconiq_user -d reconiq_db -c $sql }

function Build-Jar($folder, $jar) {
    if (Test-Path (Join-Path $folder $jar)) { return }
    Write-Host "Building $folder"
    Push-Location $folder
    # Newer Java versions run Lombok only when asked to.
    # Java 17 byte code, to match the Docker image.
    mvn -q -B clean package -DskipTests "-Djava.version=17" "-Dmaven.test.skip=true" "-Dmaven.compiler.proc=full" "-Dlombok.version=1.18.42"
    $ok = $LASTEXITCODE -eq 0
    Pop-Location
    if (-not $ok) { throw "Build failed in $folder" }
}

function Start-Demo {
    Build-Jar "backend/ingestion-service" "target/ingestion-service-0.1.0-SNAPSHOT.jar"
    Build-Jar "backend/normalization-service" "target/normalization-service-0.1.0-SNAPSHOT.jar"
    Build-Jar "backend/reporting-service" "target/reporting-service-0.1.0-SNAPSHOT.jar"
    Build-Jar "backend/resolution-service" "target/resolution-service-0.1.0-SNAPSHOT.jar"
    Build-Jar "backend/governance-service" "target/governance-service-0.0.1-SNAPSHOT.jar"
    Build-Jar "backend" "target/reconciliation-service-1.0-SNAPSHOT.jar"

    if (-not (docker images -q reconiq-demo-dashboard)) { docker compose build reporting-service ai-service dashboard }
    if ($LASTEXITCODE -ne 0) { throw "Docker build failed" }
    docker compose up -d postgres zookeeper kafka schema-registry redis keycloak
    if ($LASTEXITCODE -ne 0) { throw "Could not start the base services" }

    # Phase 2 needs its message format registered once.
    $registry = "http://localhost:8081/subjects"
    for ($i = 0; $i -lt 40; $i++) { try { $subjects = "$(Invoke-WebRequest $registry -UseBasicParsing)"; break } catch { Start-Sleep 3 } }
    if ($subjects -notmatch "txn.canonical-value") {
        & "$env:ProgramFiles\Git\bin\bash.exe" backend/normalization-service/scripts/register-schema.sh
        if ($LASTEXITCODE -ne 0) { throw "Could not register the message format" }
    }

    # Creates the audit checkpoint the first time. Later runs leave the existing one alone.
    if (-not (docker ps -aq --filter name=reconiq-governance-service)) {
        docker compose run --rm governance-service --audit.checkpoint.initialize=true | Out-Null
    }

    $services = "ingestion-service", "normalization-service", "reconciliation-service", "ai-service",
                "resolution-service", "reporting-service", "governance-service", "dashboard"
    # Phase 6 needs its trained models, which are not in Git.
    if (Test-Path "models/iforest_paysim_v1.joblib") { $services += "anomaly-service" }
    else { Write-Host "Phase 6 skipped: its model files are missing" }
    docker compose up -d $services
    if ($LASTEXITCODE -ne 0) { throw "Could not start the services" }

    & "$env:ProgramFiles\Git\bin\bash.exe" docker/keycloak/set-demo-passwords.sh
    if ($LASTEXITCODE -ne 0) { throw "Could not set the sign-in passwords" }
    Write-Host "Waiting for the services to answer"
    for ($i = 0; $i -lt 60; $i++) {
        $logs = "ingestion", "reconciliation", "resolution", "governance" | Where-Object {
            -not (docker logs --since (docker inspect -f "{{.State.StartedAt}}" "reconiq-$_-service") "reconiq-$_-service" 2>&1 | Select-String "Started \w+ in" -Quiet) }
        if (-not $logs) { break }
        Start-Sleep 4
    }
    if ($logs) { throw "Not ready: $logs" }
    Write-Host "Ready: http://localhost:5173"
}

function Send-Event($id, $source, $txn, $ref, $set, $amount, $status, $customer = "CUST1001", $type = "PAYMENT") {
    $now = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")
    $body = @{ event_id = $id; event_type = "transaction.created"; source = $source; event_timestamp = $now
        data = @{ transaction = @{ transaction_id = $txn; reference_id = $ref; settlement_id = $set
            amount = @{ value = $amount; currency = "INR" }; timestamp = $now; status = $status
            merchant_id = "MER001"; customer_id = $customer; transaction_type = $type } } } | ConvertTo-Json -Depth 6
    Invoke-RestMethod "http://localhost:8080/api/v1/ingest/event" -Method Post -ContentType "application/json" -Body $body | Out-Null
    "{0,-26} {1,10:N2}  {2}" -f $id, $amount, $source
}

function Send-Payments {
    $n = Get-Date -Format "HHmmss"   # new ids each time, because a repeated event is refused
    $gw = "PAYMENT_GATEWAY"
    Send-Event "evt_gw_ok_$n"      $gw    "TXN-OK-$n"      "REF-OK-$n"      "SET-OK-$n"    1051.32 "SUCCESS"
    Send-Event "evt_bank_ok_$n"    "BANK" "TXN-OK-$n"      "REF-OK-$n"      "SET-OK-$n"    1051.32 "SETTLED"
    Send-Event "evt_gw_split_$n"   $gw    "TXN-SPLIT-$n"   "REF-SPLIT-$n"   "SET-SPLIT-$n" 10000   "SUCCESS"
    Send-Event "evt_bank_splitA_$n" "BANK" "BANK-SPLIT-A-$n" "REF-SPLIT-A-$n" "SET-SPLIT-$n" 6000  "SETTLED"
    Send-Event "evt_bank_splitB_$n" "BANK" "BANK-SPLIT-B-$n" "REF-SPLIT-B-$n" "SET-SPLIT-$n" 4000  "SETTLED"
    Send-Event "evt_gw_fee_$n"     $gw    "TXN-FEE-$n"     "REF-FEE-$n"     "SET-FEE-$n"   5000    "SUCCESS"
    Send-Event "evt_bank_fee_$n"   "BANK" "BANK-FEE-$n"    "REF-FEE-$n"     "SET-FEE-$n"   4925    "SETTLED"
    Send-Event "evt_gw_short_$n"   $gw    "TXN-SHORT-$n"   "REF-SHORT-$n"   "SET-SHORT-$n" 8000    "SUCCESS"
    Send-Event "evt_bank_short_$n" "BANK" "BANK-SHORT-$n"  "REF-SHORT-$n"   "SET-SHORT-$n" 6500    "SETTLED"
}

# Phase 3 does not send Phase 6 anything to score, so this opens the case through Phase 5's own API.
function Send-Anomaly {
    $n = Get-Date -Format "HHmmss"
    $id = "evt_gw_large_$n"; $customer = "CUST-NEW-$n"
    Send-Event $id "PAYMENT_GATEWAY" "TXN-LARGE-$n" "REF-LARGE-$n" "SET-LARGE-$n" 2500000 "SUCCESS" $customer "TRANSFER"
    Send-Event "evt_bank_large_$n" "BANK" "TXN-LARGE-$n" "REF-LARGE-$n" "SET-LARGE-$n" 2500000 "SETTLED" $customer "TRANSFER"
    # Phase 6 stores its result against Phase 2's row, so wait for the row.
    for ($i = 0; $i -lt 20; $i++) {
        $found = docker exec reconiq-postgres psql -U reconiq_user -d reconiq_db -tAc "SELECT 1 FROM normalization.canonical_transactions WHERE event_id = '$id'"
        if ($found) { break }
        Start-Sleep 1
    }
    if (-not $found) { throw "Phase 2 has not stored $id" }
    # A new customer and a new receiver: this is their first payment, so there is no history to compare with.
    $body = @{ caseId = "CASE-P6-$n"; transactionIds = @($id, "evt_bank_large_$n"); discrepancyAmount = 0; sourcePhase = "PHASE_6"
        anomalyFeatures = @{ eventId = $id; amount = 2500000; velocity_10_steps = 1; amount_zscore_10_steps = 0
            destination_velocity_10_steps = 0; destination_transaction_count = 0; type = "TRANSFER" } } | ConvertTo-Json -Depth 5 -Compress
    # Phase 5's port is not published, so the call is made from inside its container.
    $body | docker exec -i reconiq-resolution-service curl -s -f -X POST -H "Content-Type: application/json" --data-binary "@-" http://localhost:8085/api/v1/cases
    if ($LASTEXITCODE -ne 0) { throw "Phase 5 did not accept the case" }
    Invoke-Sql "SELECT event_id, anomaly_score, pattern_score, is_anomaly, pattern_codes FROM anomaly_detection.anomaly_results ORDER BY created_at DESC LIMIT 3"
}

function Show-Status {
    docker compose ps --format "table {{.Service}}\t{{.Status}}"
    Invoke-Sql "SELECT * FROM reconciliation.match_results ORDER BY 1 DESC LIMIT 6"
    Invoke-Sql "SELECT case_id, state, anomaly_score, created_at FROM resolution.cases ORDER BY created_at DESC LIMIT 6"
}

switch ($Do) {
    "start"  { Start-Demo }
    "send"   { Send-Payments }
    "anomaly" { Send-Anomaly }
    "status" { Show-Status }
    "stop"   { docker compose stop }
}
