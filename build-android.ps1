<#
.SYNOPSIS
    Builds the CurbSpot Android app, and optionally installs and launches it.

.DESCRIPTION
    The single source of truth for local builds; build-android.bat forwards to it.
    Works in Windows PowerShell 5.1 and PowerShell 7+.

    Release signing is read from these environment variables (Gradle reads them
    directly, so passwords never appear on a command line):
        CURBSPOT_KEYSTORE            path to the .jks / .keystore file
        CURBSPOT_KEYSTORE_PASSWORD   store password
        CURBSPOT_KEY_ALIAS           key alias
        CURBSPOT_KEY_PASSWORD        key password

    Exit codes: 0 ok, 1 build or install failed, 2 missing tool or setting.

.EXAMPLE
    .\build-android.ps1 -Launch -Device emulator-5554
#>
[CmdletBinding()]
param(
    [ValidateSet('Debug', 'Release')] [string] $Configuration = 'Debug',
    [switch] $Install,
    [switch] $Launch,
    [switch] $Clean,
    [switch] $Test,
    [string] $Device,
    [string] $JdkHome
)

$ErrorActionPreference = 'Stop'
$package = 'com.curbspot.app'
$onWindows = $env:OS -eq 'Windows_NT'
if ($Launch) { $Install = $true }

function Stop-Build([string] $Message, [int] $Code = 2) {
    Write-Host "ERROR: $Message" -ForegroundColor Red
    exit $Code
}

Set-Location -LiteralPath $PSScriptRoot

# --- JDK 17+ ------------------------------------------------------------------
if ($JdkHome) {
    if (-not (Test-Path -LiteralPath (Join-Path $JdkHome 'bin'))) { Stop-Build "No JDK at '$JdkHome'." }
} elseif ($env:JAVA_HOME) {
    $JdkHome = $env:JAVA_HOME
} elseif ($env:ProgramFiles) {
    $studio = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
    if (Test-Path -LiteralPath $studio) { $JdkHome = $studio }
}

if ($JdkHome) {
    $releaseFile = Join-Path $JdkHome 'release'
    if (Test-Path -LiteralPath $releaseFile) {
        $version = Select-String -LiteralPath $releaseFile -Pattern '^JAVA_VERSION="(\d+)' | Select-Object -First 1
        if ($version -and [int] $version.Matches[0].Groups[1].Value -lt 17) {
            Stop-Build "JDK 17 or newer is required; '$JdkHome' is older. Pass jdk=<path>."
        }
    }
    $env:JAVA_HOME = $JdkHome
} elseif (-not (Get-Command java -ErrorAction SilentlyContinue)) {
    Stop-Build 'No JDK found. Install JDK 17 or Android Studio, or pass jdk=<path>.'
}

# --- Android SDK --------------------------------------------------------------
$sdk = $null
if (Test-Path -LiteralPath 'local.properties') {
    $line = Get-Content -LiteralPath 'local.properties' | Where-Object { $_ -match '^\s*sdk\.dir\s*=' } | Select-Object -Last 1
    if ($line) { $sdk = ($line -split '=', 2)[1].Trim() -replace '\\:', ':' -replace '\\\\', '\' }
}
$candidates = @($sdk, $env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)
if ($env:LOCALAPPDATA) { $candidates += Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$sdk = $candidates | Where-Object { $_ -and (Test-Path -LiteralPath $_) } | Select-Object -First 1
if (-not $sdk) { Stop-Build 'Android SDK not found. Install it with Android Studio, or set ANDROID_HOME.' }
$env:ANDROID_HOME = $sdk

# --- Settings -----------------------------------------------------------------
$hasKey = [bool] $env:MAPS_API_KEY
if (-not $hasKey -and (Test-Path -LiteralPath 'local.properties')) {
    $hasKey = [bool] (Select-String -LiteralPath 'local.properties' -Pattern '^\s*MAPS_API_KEY\s*=\s*\S')
}
if (-not $hasKey) { Write-Warning 'No MAPS_API_KEY set: the app will build, but the map will be unavailable.' }

if ($Configuration -eq 'Release') {
    $missing = 'CURBSPOT_KEYSTORE', 'CURBSPOT_KEYSTORE_PASSWORD', 'CURBSPOT_KEY_ALIAS', 'CURBSPOT_KEY_PASSWORD' |
        Where-Object { -not [Environment]::GetEnvironmentVariable($_) }
    if ($missing) { Stop-Build "A release build needs these environment variables: $($missing -join ', ')" }
    if (-not (Test-Path -LiteralPath $env:CURBSPOT_KEYSTORE)) { Stop-Build "Keystore not found: $env:CURBSPOT_KEYSTORE" }
    # Gradle resolves relative paths from app\, so hand it an absolute one.
    $env:CURBSPOT_KEYSTORE = (Resolve-Path -LiteralPath $env:CURBSPOT_KEYSTORE).Path
}

# Check for adb before the build, not after several minutes of it.
if ($Install) {
    $adbName = if ($onWindows) { 'adb.exe' } else { 'adb' }
    $adb = Join-Path (Join-Path $sdk 'platform-tools') $adbName
    if (-not (Test-Path -LiteralPath $adb)) { Stop-Build "adb not found at '$adb'. Install Android SDK Platform-Tools." }
}

# --- Build --------------------------------------------------------------------
$tasks = @()
if ($Clean) { $tasks += 'clean' }
if ($Test) { $tasks += 'testDebugUnitTest' }
$tasks += "assemble$Configuration"
if ($Configuration -eq 'Release') { $tasks += 'bundleRelease' }

$gradlew = Join-Path $PSScriptRoot $(if ($onWindows) { 'gradlew.bat' } else { 'gradlew' })
Write-Host "gradlew $($tasks -join ' ')"
& $gradlew @tasks
if ($LASTEXITCODE -ne 0) { Stop-Build "Gradle failed (exit $LASTEXITCODE). See the errors above." 1 }

$variant = $Configuration.ToLower()
$apk = Join-Path $PSScriptRoot "app/build/outputs/apk/$variant/app-$variant.apk"
if (-not (Test-Path -LiteralPath $apk)) { Stop-Build "Gradle succeeded but the APK is missing: $apk" 1 }
Write-Host "APK: $((Resolve-Path -LiteralPath $apk).Path)" -ForegroundColor Green
if ($Configuration -eq 'Release') {
    Write-Host "AAB: $(Join-Path $PSScriptRoot 'app/build/outputs/bundle/release/app-release.aab')" -ForegroundColor Green
}

# --- Install and launch -------------------------------------------------------
if ($Install) {
    $target = @()
    if ($Device) { $target = @('-s', $Device) }
    & $adb @target install -r $apk
    if ($LASTEXITCODE -ne 0) {
        Write-Host 'Connected devices:'
        & $adb devices
        Stop-Build 'Install failed. With more than one device, pass device=<serial>.' 1
    }
    if ($Launch) {
        & $adb @target shell am start -n "$package/.MainActivity"
        if ($LASTEXITCODE -ne 0) { Stop-Build 'Launch failed.' 1 }
    }
}
exit 0
