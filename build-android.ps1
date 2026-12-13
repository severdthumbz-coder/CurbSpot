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

# --- JDK 17 to 24 -------------------------------------------------------------
# Gradle 8.14 cannot run on Java 25 or newer; it fails with only the version
# number as the error message. So pick a JDK it supports, not just JAVA_HOME.
function Get-JdkVersion([string] $Path) {
    $releaseFile = Join-Path $Path 'release'
    if (-not (Test-Path -LiteralPath $releaseFile)) { return 0 }
    $match = Select-String -LiteralPath $releaseFile -Pattern '^JAVA_VERSION="(\d+)' | Select-Object -First 1
    if (-not $match) { return 0 }
    return [int] $match.Matches[0].Groups[1].Value
}

if ($JdkHome) {
    if (-not (Test-Path -LiteralPath (Join-Path $JdkHome 'bin'))) { Stop-Build "No JDK at '$JdkHome'." }
    $found = Get-JdkVersion $JdkHome
    if ($found -and ($found -lt 17 -or $found -gt 24)) {
        Stop-Build "JDK 17 to 24 is required; '$JdkHome' is JDK $found."
    }
} else {
    $places = @($env:JAVA_HOME)
    if ($env:ProgramFiles) {
        $places += Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
        foreach ($vendor in 'Java', 'Eclipse Adoptium', 'Microsoft', 'Zulu', 'Amazon Corretto') {
            $root = Join-Path $env:ProgramFiles $vendor
            if (Test-Path -LiteralPath $root) {
                $places += Get-ChildItem -LiteralPath $root -Directory |
                    Sort-Object Name -Descending | ForEach-Object { $_.FullName }
            }
        }
    }
    $java = Get-Command java -ErrorAction SilentlyContinue
    if ($java) { $places += Split-Path (Split-Path $java.Source) }

    $rejected = @()
    foreach ($place in $places) {
        if (-not $place -or -not (Test-Path -LiteralPath (Join-Path $place 'bin'))) { continue }
        $found = Get-JdkVersion $place
        if ($found -ge 17 -and $found -le 24) { $JdkHome = $place; break }
        if ($found) { $rejected += "JDK $found at $place" }
    }
    if (-not $JdkHome) {
        if ($rejected) { Write-Host "Found but unusable: $($rejected -join '; ')" }
        Stop-Build 'No JDK 17 to 24 found. Run: winget install EclipseAdoptium.Temurin.21.JDK  (or pass jdk=<path>).'
    }
}
$env:JAVA_HOME = $JdkHome
Write-Host "JDK: $JdkHome"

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
# A named copy to keep and share, e.g. dist\CurbSpot.v1.0.0.3.apk. Gradle's own file stays put,
# and this is not apk\, which check-ci.bat empties.
$version = @{}
Get-Content -LiteralPath 'version.properties' | ForEach-Object {
    if ($_ -match '^\s*(\w+)\s*=\s*(.*?)\s*$') { $version[$Matches[1]] = $Matches[2] }
}
$outDir = Join-Path $PSScriptRoot 'dist'
if ($Configuration -eq 'Release') { $outDir = Join-Path $outDir 'release' }
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$named = Join-Path $outDir "CurbSpot.v$($version['VERSION_NAME']).$($version['VERSION_CODE']).apk"
Copy-Item -LiteralPath $apk -Destination $named -Force
Write-Host "APK: $named" -ForegroundColor Green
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
