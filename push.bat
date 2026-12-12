@echo off
rem Bumps the build number, commits everything, pushes, and checks CI.
rem   push.bat "what changed"
rem   push.bat "what changed" /nowait     do not wait for the CI result
rem Change VERSION_NAME in version.properties by hand when you want a new version.
setlocal
cd /d "%~dp0"
if "%~1"=="" goto :usage

set "CHANGED="
for /f "delims=" %%i in ('git status --porcelain') do set "CHANGED=1"
if not defined CHANGED goto :push

set "NAME="
set "CODE="
for /f "usebackq tokens=1,* delims==" %%a in ("version.properties") do (
    if "%%a"=="VERSION_NAME" set "NAME=%%b"
    if "%%a"=="VERSION_CODE" set "CODE=%%b"
)
if not defined NAME goto :bad_version
if not defined CODE goto :bad_version
set /a CODE+=1
>version.properties echo VERSION_NAME=%NAME%
>>version.properties echo VERSION_CODE=%CODE%
echo Version %NAME%, build %CODE%

git add -A
if errorlevel 1 goto :failed
git commit -m "%~1 (v%NAME% build %CODE%)"
if errorlevel 1 goto :failed

:push
git push
if errorlevel 1 goto :failed
call check-ci.bat %2
exit /b %errorlevel%

:usage
echo Usage: push.bat "what changed" [/nowait]
exit /b 3
:bad_version
echo version.properties needs VERSION_NAME and VERSION_CODE lines.
exit /b 3
:failed
echo A git step failed; see the message above.
exit /b 1
