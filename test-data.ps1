# FinFlow test data seeder
# Usage: cd "D:\Portfolio Projects\FinFlow" ; .\test-data.ps1

$BASE     = "http://localhost:8080"
$EMAIL    = "demo@finflow.dev"
$PASSWORD = "password123"

# 1. Register (safe to re-run - ignores error if account exists)
try {
    Invoke-RestMethod -Method Post -Uri "$BASE/api/auth/register" `
        -ContentType "application/json" `
        -Body '{"name":"Demo Merchant","email":"demo@finflow.dev","password":"password123"}' | Out-Null
    Write-Host "Account created." -ForegroundColor Green
} catch {
    Write-Host "Account already exists - continuing." -ForegroundColor DarkGray
}

# 2. Login
$login = Invoke-RestMethod -Method Post -Uri "$BASE/api/auth/login" `
    -ContentType "application/json" `
    -Body "{`"email`":`"$EMAIL`",`"password`":`"$PASSWORD`"}"

$script:token = $login.token
$script:base  = $BASE
Write-Host "Logged in as $EMAIL" -ForegroundColor Cyan

# Helper - returns payment ID on success, $null on failure
function New-Payment {
    param([Int64]$amount, [string]$currency, [string]$desc)
    $ikey = [guid]::NewGuid().ToString()
    $body = "{`"amount`":$amount,`"currency`":`"$currency`",`"description`":`"$desc`"}"
    $h = @{
        "Authorization"    = "Bearer $script:token"
        "Content-Type"     = "application/json"
        "Idempotency-Key"  = $ikey
    }
    try {
        $r       = Invoke-RestMethod -Method Post -Uri "$script:base/api/v1/payments" -Headers $h -Body $body
        $dollars = [math]::Round($amount / 100, 2)
        $flags   = ""
        if ($r.fraudFlags.Count -gt 0) {
            $flags = " [" + ($r.fraudFlags -join ", ") + "]"
        }
        $line = "  OK  [{0,-20}] score={1,3}  `${2} {3}  - {4}{5}" -f $r.status, $r.fraudScore, $dollars, $currency, $desc, $flags
        Write-Host $line -ForegroundColor Green
        return $r.id
    } catch {
        $dollars = [math]::Round($amount / 100, 2)
        Write-Host "  ERR  `$$dollars $currency  - $desc" -ForegroundColor Red
        return $null
    }
}

# --------------------------------------------------------------------------
# Group 1 - Normal low-risk payments (score 0, SUCCEEDED)
# --------------------------------------------------------------------------
Write-Host ""
Write-Host "Group 1 - Normal payments (score: 0, expected: SUCCEEDED)" -ForegroundColor Yellow
New-Payment -amount     4500 -currency "USD" -desc "Coffee subscription - monthly"          | Out-Null
New-Payment -amount    12999 -currency "USD" -desc "SaaS license - starter plan"            | Out-Null
New-Payment -amount    89900 -currency "USD" -desc "Hardware purchase - NVMe drives"        | Out-Null
New-Payment -amount   250000 -currency "USD" -desc "Consulting retainer Q2 2026"            | Out-Null
New-Payment -amount     5000 -currency "EUR" -desc "EU vendor payment - Frankfurt office"   | Out-Null

# --------------------------------------------------------------------------
# Group 2 - High-value, crosses HIGH_AMOUNT at $10k (score: 30, SUCCEEDED)
# Keep the ID for the refund step below.
# --------------------------------------------------------------------------
Write-Host ""
Write-Host "Group 2 - High-value (score: 30, flag: HIGH_AMOUNT, expected: SUCCEEDED)" -ForegroundColor Yellow
$highId = New-Payment -amount 1200000 -currency "USD" -desc "Enterprise license - annual renewal"

# --------------------------------------------------------------------------
# Group 3 - Very-high-value + velocity = auto-reject (score: 90, FAILED)
# By now 6 payments exist in the 60s window (>= VELOCITY_THRESHOLD of 5) -> +35
# $60,000 >= $50,000 -> +55 (HIGH_AMOUNT +30, VERY_HIGH_AMOUNT +25)
# Total score: 55 + 35 = 90 -> AUTO-REJECTED
# --------------------------------------------------------------------------
Write-Host ""
Write-Host "Group 3 - Very-high + velocity = auto-reject (score: 90, expected: FAILED)" -ForegroundColor Yellow
New-Payment -amount 6000000 -currency "USD" -desc "Real estate earnest deposit" | Out-Null

# --------------------------------------------------------------------------
# Group 4 - Push velocity past 10, then high-amount = another auto-reject
# At 10+ payments: velocity score = 55 (VELOCITY_EXCEEDED + VELOCITY_VERY_HIGH)
# $15,000 HIGH_AMOUNT = +30; total 85 -> FAILED
# --------------------------------------------------------------------------
Write-Host ""
Write-Host "Group 4 - Velocity stress, then high-amount (expected: FAILED on last)" -ForegroundColor Yellow
New-Payment -amount  1000 -currency "USD" -desc "Stress test A" | Out-Null
New-Payment -amount  1000 -currency "USD" -desc "Stress test B" | Out-Null
New-Payment -amount  1000 -currency "USD" -desc "Stress test C" | Out-Null
New-Payment -amount  1000 -currency "USD" -desc "Stress test D" | Out-Null
New-Payment -amount 1500000 -currency "USD" -desc "Wire transfer - high velocity high amount" | Out-Null

# --------------------------------------------------------------------------
# Refund - partial $500 refund on the $12,000 enterprise payment
# --------------------------------------------------------------------------
Write-Host ""
if ($null -ne $highId) {
    Write-Host "Refund - partial `$500 refund on the `$12,000 enterprise payment" -ForegroundColor Yellow
    $refundBody = "{`"amount`":50000,`"reason`":`"Partial credit negotiated discount`"}"
    $h = @{
        "Authorization" = "Bearer $script:token"
        "Content-Type"  = "application/json"
    }
    try {
        $r       = Invoke-RestMethod -Method Post -Uri "$BASE/api/v1/payments/$highId/refund" -Headers $h -Body $refundBody
        $dollars = [math]::Round($r.amount / 100, 2)
        Write-Host ("  OK  Refund created - status: {0}  amount: `${1}" -f $r.status, $dollars) -ForegroundColor Green
    } catch {
        Write-Host "  ERR $($_.Exception.Message)" -ForegroundColor Red
    }
} else {
    Write-Host "Skipping refund - enterprise payment did not succeed." -ForegroundColor DarkGray
}

# --------------------------------------------------------------------------
Write-Host ""
Write-Host "Done! Open http://localhost:5173" -ForegroundColor Cyan
Write-Host "  Dashboard  - metrics cards + recent payments table (click any row)"
Write-Host "  Payments   - use status tabs to filter SUCCEEDED vs FAILED"
Write-Host "  Detail     - fraud score, flags, double-entry ledger entries per payment"
Write-Host "  Refund UI  - open the PARTIALLY_REFUNDED payment and issue another refund from the UI"
