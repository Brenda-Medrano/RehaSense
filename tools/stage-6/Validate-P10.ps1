param([switch]$Firestore)
$ErrorActionPreference = 'Stop'
# Run from repository root; validation only, no deploy.
if (-not (Test-Path -LiteralPath '.\gradlew.bat' -PathType Leaf)) { throw 'Run from repository root.' }
& .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --rerun-tasks
if ($LASTEXITCODE -ne 0) { throw 'Android build/tests/Lint failed.' }
$classes = @('FusionModelsTest','FusionSourcesTest','TemporalSynchronizerTest','ImuSignalPreprocessorTest',
    'SensorFusionEngineTest','FusionSessionCoordinatorTest','FusionPresentationPolicyTest',
    'AnalysisDocumentCodecTest','AnalysisStoragePolicyTest','SessionSummaryTest','FusionEndToEndTest')
$root = 'app/build/test-results/testDebugUnitTest'
if (-not (Test-Path -LiteralPath $root -PathType Container)) { throw 'JUnit XML results missing.' }
foreach ($class in $classes) {
    $matches = @(Get-ChildItem -LiteralPath $root -File -Filter "TEST-*.$class.xml")
    if ($matches.Count -ne 1) { throw "Missing or ambiguous JUnit result: $class" }
    [xml]$report = Get-Content -LiteralPath $matches[0].FullName -Raw
    $suite = $report.testsuite
    if (-not $suite -or [int]$suite.tests -lt 1 -or [int]$suite.failures -ne 0 -or
        [int]$suite.errors -ne 0 -or [int]$suite.skipped -ne 0) { throw "Test suite not fully passed: $class" }
    if ($class -eq 'FusionEndToEndTest' -and [int]$suite.tests -lt 6) { throw 'P10 tests incomplete.' }
    Write-Host "PASS $class ($($suite.tests) tests)"
}
if ($Firestore) {
    & npm --prefix tests/firestore ci
    if ($LASTEXITCODE -ne 0) { throw 'Firestore test dependency install failed.' }
    & npx firebase-tools emulators:exec --config firebase.p06.json --project demo-rehasense-p04 --only firestore 'npm --prefix tests/firestore test'
    if ($LASTEXITCODE -ne 0) { throw 'Firestore emulator tests failed.' }
    Write-Host 'Firestore emulator validation passed. No deployment performed.'
} else { Write-Host 'Firestore emulator NOT run. Use -Firestore before closing P09/P10.' }
Write-Host 'Android automated validation passed. Physical and clinical validation are not implied.'
