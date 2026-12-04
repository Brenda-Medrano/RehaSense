[CmdletBinding()]
param([switch]$Instrumented)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $root
try {
    $head = & git rev-parse --verify HEAD
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve Git HEAD.' }
    $status = @(& git status --porcelain)
    if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect Git status.' }
    if ($status.Count -ne 0) { throw 'Working tree must be clean. Commit or preserve local changes before validation.' }
    $required = @('gradlew.bat', 'firebase.p06.json', 'firestore.rules',
        'tests/firestore/rules.test.mjs',
        'app/src/main/java/com/rehasense/app/domain/biomechanics/session/AnalysisDocumentCodec.kt')
    foreach ($file in $required) {
        if (-not (Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing file: $file" }
    }
    if (-not (Test-Path -LiteralPath 'tests/firestore/node_modules' -PathType Container)) {
        throw 'Install test dependencies first: npm --prefix tests/firestore ci'
    }
    Get-Command npx.cmd -ErrorAction Stop | Out-Null
    Write-Host "Stage 4 validation, HEAD: $head"
    & .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --rerun-tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Android build, unit tests or lint failed.' }
    & npx.cmd firebase-tools@15.38.1 emulators:exec --config firebase.p06.json --project demo-rehasense-p04 --only firestore 'npm --prefix tests/firestore test'
    if ($LASTEXITCODE -ne 0) { throw 'Firestore emulator tests failed. Do not deploy rules.' }
    if ($Instrumented) {
        & .\gradlew.bat :app:connectedDebugAndroidTest --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Instrumented tests failed.' }
    }
    Write-Host 'Requested automated commands passed. Inspect the test totals and device test reports.'
    if (-not $Instrumented) { Write-Host 'Instrumented tests were not requested.' }
    Write-Host 'Manual device, Firebase staging, performance and professional validation are still required. No deployment was performed.'
} finally {
    Pop-Location
}
