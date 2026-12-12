@echo off
REM ============================================================================
REM  CurbSpot - Android build (batch wrapper)
REM
REM  Thin wrapper over build-android.ps1 so there is ONE source of truth for the
REM  build logic. Forwards common flags:
REM
REM    build-android.bat                 Debug APK (does NOT install; prints path)
REM    build-android.bat release         Release APK + AAB (needs keystore)
REM    build-android.bat install         Debug APK, then adb-install it
REM    build-android.bat launch          Debug APK, install, then launch the app
REM    build-android.bat launch device=emulator-5554   ...on a specific device
REM    build-android.bat release install Release, then adb-install the APK
REM    build-android.bat clean           Clean first, then Debug build
REM    build-android.bat test            Run the unit tests before building
REM
REM  Any of: release | install | launch | clean | test | device=<serial> |
REM  jdk=<path> may be combined in any order. 'launch' implies 'install'.
REM  Quote a jdk path that has spaces: jdk="C:\Program Files\Java\jdk-17"
REM  'nocore' and 'skipworkload' are accepted and ignored (nothing to do here).
REM
REM  Release signing comes from the CURBSPOT_KEYSTORE* environment variables
REM  (see build-android.ps1 for the full list).
REM  Exit codes: 0 ok, 1 build or install failed, 2 missing tool or bad argument.
REM ============================================================================

setlocal EnableDelayedExpansion
pushd "%~dp0"

set "CONFIG=Debug"
set "PS_ARGS="

:parse
if "%~1"=="" goto run
set "NAME="
set "VALUE="
for /f "tokens=1* delims==" %%a in ("%~1") do (
    set "NAME=%%a"
    set "VALUE=%%b"
)
if /i "!NAME!"=="device" goto valued
if /i "!NAME!"=="jdk" goto valued
if /i "!NAME!"=="release" (set "CONFIG=Release" & goto next)
if /i "!NAME!"=="install" (set "PS_ARGS=!PS_ARGS! -Install" & goto next)
if /i "!NAME!"=="launch" (set "PS_ARGS=!PS_ARGS! -Launch" & goto next)
if /i "!NAME!"=="clean" (set "PS_ARGS=!PS_ARGS! -Clean" & goto next)
if /i "!NAME!"=="test" (set "PS_ARGS=!PS_ARGS! -Test" & goto next)
if /i "!NAME!"=="nocore" goto next
if /i "!NAME!"=="skipworkload" goto next
echo Unknown argument: %1
goto bad

:valued
REM  cmd treats '=' as a separator, so an unquoted device=x arrives as two
REM  arguments. A quoted "device=x" arrives as one. Handle both.
if defined VALUE goto have_value
set "VALUE=%~2"
shift
:have_value
if not defined VALUE (echo !NAME!= needs a value. & goto bad)
if "!VALUE:~-1!"=="\" set "VALUE=!VALUE:~0,-1!"
if /i "!NAME!"=="device" set "PS_ARGS=!PS_ARGS! -Device "!VALUE!""
if /i "!NAME!"=="jdk" set "PS_ARGS=!PS_ARGS! -JdkHome "!VALUE!""
:next
shift
goto parse

:bad
popd
endlocal & exit /b 2

:run
REM Prefer PowerShell 7+ (pwsh) if present, else Windows PowerShell.
set "PWSH=powershell"
where pwsh >nul 2>&1
if not errorlevel 1 set "PWSH=pwsh"

echo Running: !PWSH! build-android.ps1 -Configuration %CONFIG%!PS_ARGS!
!PWSH! -NoProfile -ExecutionPolicy Bypass -File "build-android.ps1" -Configuration %CONFIG%!PS_ARGS!
set "EXITCODE=!errorlevel!"

popd
endlocal & exit /b %EXITCODE%
