@echo off
rem Reports the GitHub Actions result for the current commit.
rem   check-ci.bat           wait for the run, then save the APK or the failure log
rem   check-ci.bat /nowait   report the current state and return at once
rem Exit codes: 0 passed, 1 failed or cancelled, 2 still running, 3 could not check
setlocal
cd /d "%~dp0"

where git >nul 2>nul || goto :no_git
where gh >nul 2>nul || goto :no_gh
call gh auth status >nul 2>nul
if errorlevel 1 goto :no_auth

set "SHA="
for /f "delims=" %%i in ('git rev-parse HEAD 2^>nul') do set "SHA=%%i"
if not defined SHA goto :no_commit

set "TRIES=0"
:find_run
set "RUN="
for /f "delims=" %%i in ('gh run list --workflow android.yml --commit %SHA% --limit 1 --json databaseId --jq ".[].databaseId"') do set "RUN=%%i"
if defined RUN goto :found
set /a TRIES+=1
if %TRIES% geq 6 goto :no_run
echo Waiting for GitHub to register the run...
ping -n 6 127.0.0.1 >nul
goto :find_run

:found
if /i "%~1"=="/nowait" goto :report
call gh run watch %RUN% --interval 10

:report
set "STATUS="
set "RESULT="
for /f "delims=" %%i in ('gh run view %RUN% --json status --jq ".status"') do set "STATUS=%%i"
for /f "delims=" %%i in ('gh run view %RUN% --json conclusion --jq ".conclusion"') do set "RESULT=%%i"
echo.
echo Commit : %SHA%
echo Run    : %RUN%
echo Status : %STATUS% %RESULT%
if not defined STATUS goto :query_failed
if not "%STATUS%"=="completed" exit /b 2
if not "%RESULT%"=="success" goto :failed

if exist apk rmdir /s /q apk
call gh run download %RUN% --name curbspot-debug-apk --dir apk
if errorlevel 1 goto :no_artifact
echo CI passed. APK saved in "%CD%\apk".
exit /b 0

:no_artifact
echo CI passed: the app built and the tests passed.
echo No APK could be downloaded. A full GitHub artifact storage quota is one cause:
echo see the Upload APK step with: gh run view %RUN%
echo To get an APK now, run: build-android.bat
exit /b 0

:failed
call gh run view %RUN% --log-failed > ci-failure.log 2>&1
echo CI failed. The failing step's log is in "%CD%\ci-failure.log".
echo Compiler errors, if any:
findstr /c:"Z e: " /c:" error: " /c:"What went wrong" /c:"##[error]" ci-failure.log
exit /b 1

:no_git
echo git was not found. Install it from https://git-scm.com
exit /b 3
:no_gh
echo GitHub CLI was not found. Install it: winget install GitHub.cli
exit /b 3
:no_auth
echo GitHub CLI is not signed in. Run: gh auth login
exit /b 3
:no_commit
echo No commit here yet.
exit /b 3
:no_run
echo No "Android CI" run found for %SHA%. Has this commit been pushed?
exit /b 3
:query_failed
echo Could not read the run from GitHub.
exit /b 3
