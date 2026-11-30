param(
    [string]$RepositoryPath = (Get-Location).Path,
    [switch]$CheckOnly
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath $RepositoryPath).Path
if (-not (Test-Path -LiteralPath (Join-Path $root '.git'))) {
    throw 'RepositoryPath debe apuntar a la raiz del repositorio.'
}
$branch = (& git -C $root branch --show-current)
$rc = $LASTEXITCODE
if ($rc -ne 0 -or [string]::IsNullOrWhiteSpace($branch)) {
    throw "No se pudo leer la rama Git de $root (exit=$rc)."
}
Write-Host "Rama detectada: $branch"
if ($branch -notlike 'feature/stage-2-p12-*') {
    throw 'Crea o selecciona la rama feature/stage-2-p12-integration-security.'
}
$changes = @(& git -C $root status --porcelain)
$rc = $LASTEXITCODE
if ($rc -ne 0) { throw 'git status fallo.' }
if ($changes.Count -gt 0) { throw "Existen cambios sin guardar: $($changes -join '; ')" }
$need = @(
    'app/src/main/java/com/rehasense/app/data/remote/firebase/FirebaseRehabProgramRepository.kt',
    'app/src/main/java/com/rehasense/app/domain/programs/RehabProgramPolicy.kt',
    'app/src/main/java/com/rehasense/app/domain/exercises/OfflineCatalogPolicy.kt',
    'tests/firestore/rules.test.mjs',
    'firestore.rules',
    'firebase.p06.json'
)
foreach ($file in $need) {
    if (-not (Test-Path -LiteralPath (Join-Path $root $file))) { throw "Falta archivo: $file" }
}
$base = Split-Path -Parent $PSScriptRoot
$patches = @(Get-ChildItem -LiteralPath (Join-Path $base 'patches') -Filter '*.patch' | Sort-Object Name)
if ($patches.Count -ne 6) { throw "Se esperaban 6 parches; se encontraron $($patches.Count)" }
& git -C $root apply --check $patches[0].FullName
if ($LASTEXITCODE -ne 0) { throw 'El primer parche no es compatible con tu rama.' }
Write-Host 'CHECK OK: rama, arbol limpio, requisitos P11 y parche 0001 compatibles.'
Write-Host 'No se modificaron archivos.'
