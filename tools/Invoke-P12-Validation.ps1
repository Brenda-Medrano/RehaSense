param(
    [string]$RepositoryPath = (Get-Location).Path
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath $RepositoryPath).Path
$gitRoot = (& git -C $root rev-parse --show-toplevel)
$gitCode = $LASTEXITCODE
if ($gitCode -ne 0 -or [string]::IsNullOrWhiteSpace($gitRoot)) { throw 'Ruta Git invalida.' }
if (-not (Test-Path -LiteralPath (Join-Path $root 'gradlew.bat'))) { throw 'Falta gradlew.bat en la raiz del proyecto.' }
function Check-Last([string]$stage) {
    if ($LASTEXITCODE -ne 0) { throw "Fallo $stage. Codigo: $LASTEXITCODE" }
}
Push-Location -LiteralPath $root
try {
    Write-Host '1/4 Compilacion Android'
    & .\gradlew.bat :app:assembleDebug
    Check-Last 'assembleDebug'
    Write-Host '2/4 Pruebas unitarias Android'
    & .\gradlew.bat :app:testDebugUnitTest
    Check-Last 'testDebugUnitTest'
    Write-Host '3/4 Dependencias de pruebas Firestore'
    if (Test-Path -LiteralPath 'tests/firestore/package-lock.json') {
        & npm --prefix tests/firestore ci
    } else {
        & npm --prefix tests/firestore install
    }
    Check-Last 'npm install/ci'
    Write-Host '4/4 Reglas de Firestore contra emulador'
    & npx firebase-tools emulators:exec --config firebase.p06.json --project demo-rehasense-p04 --only firestore 'npm --prefix tests/firestore test'
    Check-Last 'Firestore emulator tests'
    Write-Host 'CHECK OK: todas las pruebas obligatorias pasaron.'
    Write-Host 'NOTA: el chequeo npm audit y las pruebas manuales siguen siendo requisitos de liberacion.'
} finally {
    Pop-Location
}
