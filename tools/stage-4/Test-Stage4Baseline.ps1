[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$source = 'app/src/main/java/com/rehasense/app'
$required = @(
    'app/build.gradle.kts'
    'gradle/libs.versions.toml'
    'app/src/main/assets/pose_landmarker_lite.task'
    "$source/domain/pose/BodyLandmark.kt"
    "$source/domain/pose/PoseCoordinates.kt"
    "$source/domain/pose/PoseFrame.kt"
    "$source/domain/pose/PoseLandmark.kt"
    "$source/domain/pose/PoseQuality.kt"
    "$source/domain/pose/PoseQualityPolicy.kt"
    "$source/domain/repository/PoseDetectionRepository.kt"
    "$source/data/pose/MediaPipePoseDetector.kt"
    "$source/data/pose/PoseResultMapper.kt"
    "$source/data/camera/PoseRotation.kt"
    "$source/data/camera/PoseSessionRepository.kt"
    "$source/data/camera/LatestResultDispatcher.kt"
    "$source/data/camera/InferencePerformance.kt"
    "$source/presentation/pose/CameraAnalysisScreen.kt"
    "$source/data/local/entity/BiomechanicalResultEntity.kt"
    "$source/domain/repository/RehabSessionRepository.kt"
    "$source/data/remote/firebase/FirebaseRehabSessionRepository.kt"
    'app/src/androidTest/java/com/rehasense/app/pose/VisionIntegrationTest.kt'
    'gradlew.bat'
)

Push-Location $root
try {
    $head = & git rev-parse --verify HEAD
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve HEAD.' }
    $branch = & git branch --show-current
    if ($LASTEXITCODE -ne 0 -or -not $branch) { throw 'An active Git branch is required.' }
    $base = & git rev-parse --verify origin/main
    if ($LASTEXITCODE -ne 0) { throw 'origin/main is unavailable. Run git fetch origin first.' }
    Write-Host "Branch: $branch"
    Write-Host "HEAD: $head"
    Write-Host "origin/main: $base"

    $status = @(& git status --porcelain)
    if ($LASTEXITCODE -ne 0) { throw 'Cannot read Git status.' }
    if ($status.Count -gt 0) { throw "Working tree is not clean:`n$($status -join "`n")" }
    & git merge-base --is-ancestor $base $head
    if ($LASTEXITCODE -ne 0) { throw 'HEAD is not based on the current local origin/main reference.' }

    $tracked = @(& git ls-tree -r --name-only HEAD)
    if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect the committed tree.' }
    $missing = @($required | Where-Object {
        ($tracked -cnotcontains $_) -or -not (Test-Path -LiteralPath $_ -PathType Leaf)
    })
    if ($missing.Count -gt 0) { throw "Missing baseline files:`n$($missing -join "`n")" }
    Write-Host "Baseline files present: $($required.Count)"

    & .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --rerun-tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Gradle baseline failed (exit $LASTEXITCODE)." }

    Write-Host 'P01 BASELINE PASSED' -ForegroundColor Green
    Write-Host 'Instrumented tests and clinical validation were not executed by this script.'
} finally {
    Pop-Location
}
